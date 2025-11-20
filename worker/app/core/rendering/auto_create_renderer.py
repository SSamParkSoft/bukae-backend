import logging
import os
import requests
import tempfile
import shutil
from typing import List, Dict, Tuple

from moviepy.editor import (
    ImageClip,
    concatenate_videoclips,
    AudioFileClip,
    ColorClip,
    CompositeVideoClip,
    TextClip,
    VideoClip,
)

from .clip_utils import safe_close_clip
from .elements import create_watermark_clip
from .video_constants import (
    SHORTS_W, SHORTS_H, SUBTITLE_AREA_HEIGHT, CONTENT_AREA_H, 
    FONT_PATH, ZOOM_RATIO, SUBTITLE_STYLE, WATERMARK_STYLE, 
    VIDEO_ENCODING_PARAMS, CONTENT_AREA_W
)

logger = logging.getLogger(__name__)

# --- Helper Functions ---

def _download_images(image_script_pairs: List[Dict]) -> Tuple[str, List[str]]:
    """이미지를 다운로드하고 임시 디렉토리 및 파일 경로 목록을 반환합니다."""
    temp_image_dir = tempfile.mkdtemp()
    downloaded_image_paths = []
    logger.info("이미지 다운로드 시작...")
    for i, pair in enumerate(image_script_pairs):
        url = pair["imageUrl"]
        img_path = os.path.join(temp_image_dir, f"image_{i:03d}.jpg")
        try:
            response = requests.get(url, stream=True, timeout=(5, 30))
            response.raise_for_status()
            with open(img_path, "wb") as f:
                shutil.copyfileobj(response.raw, f)
            downloaded_image_paths.append(img_path)
        except Exception as e:
            logger.warning(f"이미지 다운로드 실패: {url} - {e}, 이 이미지는 건너뜁니다.")
            downloaded_image_paths.append(None)
    
    if not any(downloaded_image_paths):
        shutil.rmtree(temp_image_dir)
        raise ValueError("다운로드에 성공한 이미지가 없습니다.")
        
    return temp_image_dir, downloaded_image_paths


def _create_zoomed_image_clip(img_path: str, duration: float) -> CompositeVideoClip:
    """줌인 효과가 적용된 이미지 클립을 생성합니다."""
    img_clip = ImageClip(img_path)
    
    # 콘텐츠 영역에 맞게 이미지 스케일링 및 크롭
    scale_w = CONTENT_AREA_W / img_clip.w
    scale_h = CONTENT_AREA_H / img_clip.h
    scale_factor = max(scale_w, scale_h)
    resized_clip = img_clip.resize(scale_factor)
    
    cropped_clip = resized_clip.crop(
        x_center=resized_clip.w / 2, y_center=resized_clip.h / 2,
        width=CONTENT_AREA_W, height=CONTENT_AREA_H
    )

    # 줌인 효과 함수
    def resize_func(t):
        return 1 + (ZOOM_RATIO - 1) * (t / duration)

    zoomed_clip = cropped_clip.resize(resize_func).set_position(('center', 'center'))

    # 캔버스 위에 줌 클립 합성
    canvas = ColorClip(size=(CONTENT_AREA_W, CONTENT_AREA_H), color=(0,0,0), duration=duration)
    final_image_clip = CompositeVideoClip([canvas, zoomed_clip], size=(CONTENT_AREA_W, CONTENT_AREA_H))
    final_image_clip = final_image_clip.set_position(("center", 0))

    # 중간 클립 정리
    safe_close_clip(img_clip)
    safe_close_clip(resized_clip)
    safe_close_clip(cropped_clip)
    
    return final_image_clip


def _create_subtitle_clip(text: str) -> TextClip:
    """스타일이 적용된 자막 클립을 생성합니다."""
    style = SUBTITLE_STYLE.copy()
    style["size"] = (SHORTS_W - 120, SUBTITLE_AREA_HEIGHT - 60)
    
    subtitle_clip = TextClip(text, **style)
    subtitle_y_pos = CONTENT_AREA_H + 5
    return subtitle_clip.set_position(("center", subtitle_y_pos))


def _apply_watermark(video_clip: VideoClip) -> CompositeVideoClip:
    """비디오 클립에 워터마크를 적용합니다."""
    logger.info("워터마크 생성 및 적용 시작...")
    watermark_text = os.getenv("DEFAULT_WATERMARK_TEXT", "Bookae")
    watermark_clip = create_watermark_clip(video_clip.duration, watermark_text, FONT_PATH)

    if not watermark_clip:
        logger.warning("워터마크 클립 생성에 실패하여 원본 비디오를 반환합니다.")
        return video_clip

    margin = WATERMARK_STYLE["margin"]
    wm_x = SHORTS_W - watermark_clip.w - margin
    wm_y = CONTENT_AREA_H + int(SUBTITLE_AREA_HEIGHT / 2 - watermark_clip.h / 2)
    
    watermark_overlay = watermark_clip.set_pos((wm_x, wm_y)).set_opacity(WATERMARK_STYLE["opacity"])
    
    final_video = CompositeVideoClip([video_clip, watermark_overlay], size=(SHORTS_W, SHORTS_H))

    # 중간 클립 정리
    safe_close_clip(watermark_overlay)
    
    return final_video


# --- Main Function ---

def create_video_from_image_audio_pairs(
    image_script_pairs: List[Dict], audio_paths: List[str], output_path: str
) -> str:
    """
    이미지-스크립트 쌍과 오디오 목록을 받아 자막을 포함한 비디오를 생성합니다. (리팩토링됨)
    """
    if not image_script_pairs or not audio_paths or len(image_script_pairs) != len(audio_paths):
        raise ValueError("입력 데이터의 길이가 일치하지 않거나 비어있습니다.")

    temp_image_dir, downloaded_image_paths = _download_images(image_script_pairs)
    
    video_clips = []
    clips_to_close = []

    try:
        # 1. 각 씬(Scene)에 대한 비디오 클립 생성
        for i, (img_path, audio_path) in enumerate(zip(downloaded_image_paths, audio_paths)):
            if not img_path or not os.path.exists(audio_path):
                logger.warning(f"이미지 또는 오디오 파일이 없어 {i+1}번째 클립을 건너뜁니다.")
                continue

            script_text = image_script_pairs[i]["script"]
            
            audio_clip = AudioFileClip(audio_path)
            clips_to_close.append(audio_clip)
            clip_duration = audio_clip.duration
            logger.info(f"{i+1}번째 이미지 클립 생성 시작... (길이: {clip_duration:.2f}초)")

            # 헬퍼 함수를 사용하여 각 구성 요소 생성
            final_image_clip = _create_zoomed_image_clip(img_path, clip_duration)
            subtitle_clip = _create_subtitle_clip(script_text)
            
            # 배경 및 최종 합성
            background = ColorClip(size=(SHORTS_W, SHORTS_H), color=(0, 0, 0), duration=clip_duration)
            
            composite_clip = CompositeVideoClip(
                [background, final_image_clip, subtitle_clip], size=(SHORTS_W, SHORTS_H)
            ).set_duration(clip_duration).set_audio(audio_clip)

            video_clips.append(composite_clip)
            clips_to_close.extend([final_image_clip, subtitle_clip, background])

        if not video_clips:
            raise ValueError("생성된 비디오 클립이 없습니다.")

        # 2. 모든 씬 클립을 하나로 합치기
        final_video = concatenate_videoclips(video_clips, method="compose")
        clips_to_close.append(final_video)

        # 3. 워터마크 적용
        final_video_with_wm = _apply_watermark(final_video)
        if final_video_with_wm != final_video:
             clips_to_close.append(final_video_with_wm)

        # 4. 최종 비디오 파일로 저장
        logger.info(f"최종 비디오 저장: {output_path}")
        final_video_with_wm.write_videofile(
            output_path,
            **VIDEO_ENCODING_PARAMS,
            logger="bar"
        )
        logger.info(f"✅ 최종 비디오 생성 완료: {output_path}")

        return output_path

    except Exception as e:
        logger.error(f"❌ 비디오 생성 중 오류 발생: {e}", exc_info=True)
        raise
    finally:
        # 모든 생성된 클립과 임시 디렉토리 정리
        for clip in video_clips:
            safe_close_clip(clip)
        for clip in clips_to_close:
            safe_close_clip(clip)
        if os.path.exists(temp_image_dir):
            shutil.rmtree(temp_image_dir)



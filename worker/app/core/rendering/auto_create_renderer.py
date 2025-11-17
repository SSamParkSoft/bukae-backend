import logging
import os
import requests
import tempfile
import shutil
from typing import List, Dict

from moviepy.editor import (
    ImageClip,
    concatenate_videoclips,
    AudioFileClip,
    ColorClip,
    CompositeVideoClip,
    TextClip,
)

from .clip_utils import safe_close_clip
from .elements import create_watermark_clip
from .video_constants import SHORTS_W, SHORTS_H

logger = logging.getLogger(__name__)


def create_video_from_image_audio_pairs(
    image_script_pairs: List[Dict], audio_paths: List[str], output_path: str
) -> str:
    """
    이미지-스크립트 쌍과 개별 오디오 파일 경로 목록을 받아 자막을 포함한 비디오를 생성합니다.
    각 이미지는 해당 오디오의 길이에 맞춰 표시되며, 스크립트는 자막으로 렌더링됩니다.
    """
    if (
        not image_script_pairs
        or not audio_paths
        or len(image_script_pairs) != len(audio_paths)
    ):
        raise ValueError("입력 데이터의 길이가 일치하지 않거나 비어있습니다.")

    temp_image_dir = tempfile.mkdtemp()
    video_clips = []
    downloaded_image_paths = []
    font_path = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf"

    try:
        logger.info("이미지 다운로드 시작...")
        for i, pair in enumerate(image_script_pairs):
            url = pair["imageUrl"]
            try:
                response = requests.get(url, stream=True, timeout=(5, 30))
                response.raise_for_status()
                img_path = os.path.join(temp_image_dir, f"image_{i:03d}.jpg")
                with open(img_path, "wb") as f:
                    shutil.copyfileobj(response.raw, f)
                downloaded_image_paths.append(img_path)
            except Exception as e:
                logger.warning(f"이미지 다운로드 실패: {url} - {e}")
                downloaded_image_paths.append(None)

        if not any(downloaded_image_paths):
            raise ValueError("다운로드에 성공한 이미지가 없습니다.")

        SUBTITLE_AREA_HEIGHT = 350
        CONTENT_AREA_W = SHORTS_W
        CONTENT_AREA_H = SHORTS_H - SUBTITLE_AREA_HEIGHT

        for i, (img_path, audio_path) in enumerate(
            zip(downloaded_image_paths, audio_paths)
        ):
            if not img_path or not os.path.exists(audio_path):
                logger.warning(f"이미지 또는 오디오 파일이 없어 {i+1}번째 클립을 건너뜁니다.")
                continue

            script_text = image_script_pairs[i]["script"]
            audio_clip = AudioFileClip(audio_path)
            clip_duration = audio_clip.duration

            logger.info(f"{i+1}번째 이미지 클립 생성 시작... (길이: {clip_duration:.2f}초)")

            # 1. 이미지 클립 준비 (비율 유지 및 줌인 효과)
            img_clip = ImageClip(img_path)

            # 가로/세로 비율을 유지하면서 콘텐츠 영역을 꽉 채우도록 리사이즈
            scale_w = CONTENT_AREA_W / img_clip.w
            scale_h = CONTENT_AREA_H / img_clip.h
            scale_factor = max(scale_w, scale_h)
            resized_clip = img_clip.resize(scale_factor)

            # 중앙을 기준으로 콘텐츠 영역 크기로 자르기
            x_center = resized_clip.w / 2
            y_center = resized_clip.h / 2
            cropped_clip = resized_clip.crop(
                x_center=x_center, y_center=y_center, 
                width=CONTENT_AREA_W, height=CONTENT_AREA_H
            )

            # 줌인 효과 적용 (10% 확대)
            zoom_ratio = 1.10
            def resize_func(t):
                # 시간에 따라 1.0배에서 zoom_ratio배까지 점진적으로 크기 변경
                return 1 + (zoom_ratio - 1) * (t / clip_duration)

            zoomed_clip = cropped_clip.resize(resize_func)
            # 확대되는 클립의 중앙이 화면 중앙에 오도록 배치
            zoomed_clip = zoomed_clip.set_position(('center', 'center'))

            # 기준이 될 캔버스 클립 생성 (줌인 시 잘려나갈 영역을 위함)
            canvas = ColorClip(size=(CONTENT_AREA_W, CONTENT_AREA_H), color=(0,0,0), duration=clip_duration)
            # 캔버스 위에 줌인 클립을 얹고, 최종적으로 콘텐츠 영역 상단에 배치
            final_image_clip = CompositeVideoClip([canvas, zoomed_clip], size=(CONTENT_AREA_W, CONTENT_AREA_H))
            final_image_clip = final_image_clip.set_position(("center", 0))


            # 2. 자막 클립 준비
            subtitle_clip = TextClip(
                script_text,
                fontsize=60, # 글자 크기 증가
                color="white",
                font=font_path,
                stroke_color="black",
                stroke_width=3,
                method="caption",
                size=(SHORTS_W - 120, SUBTITLE_AREA_HEIGHT - 60), # 폭 감소
                align="center",
            )
            # 자막 위치를 자막 영역 상단으로 조정 (더 위로)
            subtitle_y_pos = CONTENT_AREA_H + 5 
            subtitle_clip = subtitle_clip.set_position(("center", subtitle_y_pos))

            # 3. 배경 및 합성
            background = ColorClip(
                size=(SHORTS_W, SHORTS_H), color=(0, 0, 0), duration=clip_duration
            )

            composite_clip = CompositeVideoClip(
                [background, final_image_clip, subtitle_clip], size=(SHORTS_W, SHORTS_H)
            )
            composite_clip = composite_clip.set_duration(clip_duration).set_audio(
                audio_clip
            )

            video_clips.append(composite_clip)

            safe_close_clip(img_clip)
            safe_close_clip(resized_clip)
            safe_close_clip(cropped_clip)
            # zoomed_clip, canvas, final_image_clip 등은 composite_clip에 포함되므로 여기서 닫지 않음
            # audio_clip은 composite_clip에 포함되었으므로 여기서 닫지 않습니다.

        if not video_clips:
            raise ValueError("생성된 비디오 클립이 없습니다.")

        final_video = concatenate_videoclips(video_clips, method="compose")

        logger.info("워터마크 생성 및 적용 시작...")
        watermark_text = os.getenv("DEFAULT_WATERMARK_TEXT", "Bookae")
        watermark_clip = create_watermark_clip(
            final_video.duration, watermark_text, font_path
        )

        if watermark_clip:
            margin = 30
            wm_x = SHORTS_W - watermark_clip.w - margin
            # 워터마크 위치를 검은 바 높이 기준 절반에 위치도록 조정
            wm_y = CONTENT_AREA_H + int(SUBTITLE_AREA_HEIGHT / 2 - watermark_clip.h / 2)
            watermark_clip = watermark_clip.set_pos((wm_x, wm_y)).set_opacity(0.6)
            final_video_with_wm = CompositeVideoClip(
                [final_video, watermark_clip], size=(SHORTS_W, SHORTS_H)
            )
        else:
            final_video_with_wm = final_video

        logger.info(f"최종 비디오 저장: {output_path}")
        final_video_with_wm.write_videofile(
            output_path,
            codec="libx264",
            audio_codec="aac",
            fps=24,
            preset="medium",
            threads=4,
            logger="bar",
        )
        logger.info(f"✅ 최종 비디오 생성 완료: {output_path}")

        safe_close_clip(final_video)
        if "final_video_with_wm" in locals() and final_video_with_wm != final_video:
            safe_close_clip(final_video_with_wm)
        if watermark_clip:
            safe_close_clip(watermark_clip)

        return output_path

    except Exception as e:
        logger.error(f"❌ 비디오 생성 중 오류 발생: {e}", exc_info=True)
        raise
    finally:
        for clip in video_clips:
            safe_close_clip(clip)
        if os.path.exists(temp_image_dir):
            shutil.rmtree(temp_image_dir)

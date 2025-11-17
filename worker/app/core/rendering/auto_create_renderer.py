import logging
import os
import requests
import tempfile
import shutil
from typing import List, Optional

from moviepy.editor import ImageClip, concatenate_videoclips, AudioFileClip, ColorClip, CompositeVideoClip

from .clip_utils import safe_close_clip
from .elements import create_watermark_clip
from .video_constants import SHORTS_W, SHORTS_H

logger = logging.getLogger(__name__)

def create_slideshow_from_images_and_audio(
    image_urls: List[str],
    audio_path: str,
    output_path: str
) -> str:
    """
    이미지 URL 리스트와 TTS로 생성된 오디오 파일을 받아 슬라이드쇼 비디오를 생성합니다.
    오디오 길이에 맞춰 각 이미지의 노출 시간이 자동으로 조절됩니다.
    이미지(콘텐츠)는 콘텐츠 영역의 맨 아래(검은 바 바로 위) 중앙에 배치되고,
    워터마크는 하단 검은 바 내부 오른쪽에 위치합니다.
    """
    if not image_urls:
        raise ValueError("이미지 URL 리스트가 비어있습니다.")
    if not audio_path or not os.path.exists(audio_path):
        raise ValueError("오디오 파일이 존재하지 않습니다.")

    temp_image_dir = tempfile.mkdtemp()
    image_clips = []
    downloaded_image_paths = []
    
    try:
        logger.info("이미지 다운로드 시작...")
        for i, url in enumerate(image_urls):
            try:
                # 간단한 timeout 추가 (연결, 읽기)
                response = requests.get(url, stream=True, timeout=(5, 30))
                response.raise_for_status()
                img_path = os.path.join(temp_image_dir, f"image_{i:03d}.jpg")
                with open(img_path, 'wb') as f:
                    shutil.copyfileobj(response.raw, f)
                downloaded_image_paths.append(img_path)
            except Exception as e:
                logger.warning(f"이미지 다운로드 실패: {url} - {e}")
                continue
        
        if not downloaded_image_paths:
            raise ValueError("다운로드에 성공한 이미지가 없습니다.")

        audio_clip = AudioFileClip(audio_path)
        total_duration = audio_clip.duration
        image_duration = total_duration / len(downloaded_image_paths)

        logger.info("이미지 클립 생성 시작... (각 %.2f 초)", image_duration)

        # 하단 자막/워터마크 영역 높이 (슬라이드쇼 전체에서 동일하게 사용)
                # 하단 자막/워터마크 영역 높이 (슬라이드쇼 전체에서 동일하게 사용)
        SUBTITLE_AREA_HEIGHT = 350
        CONTENT_AREA_W = SHORTS_W
        CONTENT_AREA_H = SHORTS_H - SUBTITLE_AREA_HEIGHT

        for img_path in downloaded_image_paths:
            # 원본 이미지 클립 로드
            clip = ImageClip(img_path)

            # 이미지를 콘텐츠 영역에 맞게 리사이즈 (업스케일 방지 포함)
            scale_factor = min(CONTENT_AREA_W / clip.w, CONTENT_AREA_H / clip.h, 1.0)
            resized_clip = clip.resize(scale_factor)

            # --- 변경된 부분: 리사이즈된 이미지를 '콘텐츠 영역의 정중앙'에 배치 ---
            # 수평 중앙: "center"
            # 수직 중앙: (CONTENT_AREA_H - 이미지_높이) / 2  (즉 하단 검은바를 제외한 영역의 중앙)
            image_y_pos = int((CONTENT_AREA_H - resized_clip.h) / 2)
            resized_clip = resized_clip.set_position(("center", image_y_pos))
            # ---------------------------------------------------------------------

            # 전체 화면 크기의 검은색 배경 클립 생성 (하단은 자동으로 검은 바)
            background = ColorClip(size=(SHORTS_W, SHORTS_H), color=(0, 0, 0), duration=image_duration)

            # 배경 위에 리사이즈된 이미지 클립 합성
            final_clip = CompositeVideoClip([background, resized_clip], size=(SHORTS_W, SHORTS_H))
            final_clip = final_clip.set_duration(image_duration)
            
            image_clips.append(final_clip)

            # 중간 클립 메모리 해제
            safe_close_clip(clip)
            safe_close_clip(resized_clip)

            
        slideshow_clip = concatenate_videoclips(image_clips, method="compose")
        slideshow_clip = slideshow_clip.set_audio(audio_clip)

        # --- 워터마크 추가 로직 (하단 검은 바 내부 오른쪽 중앙에 배치) ---
        logger.info("워터마크 생성 및 적용 시작...")
        watermark_text = os.getenv("DEFAULT_WATERMARK_TEXT", "Bookae")
        font_path = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf"
        watermark_clip = create_watermark_clip(slideshow_clip.duration, watermark_text, font_path)
        
        if watermark_clip:
            # 워터마크를 '검은 바 내부'의 오른쪽 중앙으로 위치시키기
            margin = 20
            content_area_h = CONTENT_AREA_H  # SHORTS_H - SUBTITLE_AREA_HEIGHT

            # 계산: x는 우측에서 margin 만큼, y는 검은바 내부 세로 중앙
            wm_x = SHORTS_W - watermark_clip.w - margin
            wm_y = content_area_h + int((SUBTITLE_AREA_HEIGHT - watermark_clip.h) / 2)

            # 안전 클램프 (화면 밖으로 나가지 않도록)
            wm_x = max(margin, min(wm_x, SHORTS_W - watermark_clip.w - margin))
            wm_y = max(content_area_h, min(wm_y, SHORTS_H - watermark_clip.h - margin))

            watermark_clip = watermark_clip.set_pos((wm_x, wm_y)).set_opacity(0.6)

            # 합성
            final_clip = CompositeVideoClip([slideshow_clip, watermark_clip], size=(SHORTS_W, SHORTS_H))
        else:
            logger.warning("워터마크 클립 생성에 실패하여 워터마크 없이 진행합니다.")
            final_clip = slideshow_clip
        # -------------------------

        logger.info(f"슬라이드쇼 비디오 저장: {output_path}")
        final_clip.write_videofile(
            output_path,
            codec="libx264",
            audio_codec="aac",
            fps=24,
            preset="medium",
            threads=4,
            logger='bar'
        )
        logger.info(f"✅ 슬라이드쇼 비디오 생성 완료: {output_path}")
        
        # 합성 클립 메모리 해제
        safe_close_clip(slideshow_clip)
        if watermark_clip is not None:
            safe_close_clip(watermark_clip)
        if 'final_clip' in locals() and final_clip != slideshow_clip:
            safe_close_clip(final_clip)

        # audio 클립 안전 종료
        try:
            safe_close_clip(audio_clip)
        except Exception:
            pass

        return output_path

    except Exception as e:
        logger.error(f"❌ 슬라이드쇼 비디오 생성 중 오류 발생: {e}", exc_info=True)
        raise
    finally:
        for clip in image_clips:
            try:
                safe_close_clip(clip)
            except Exception:
                pass
        if os.path.exists(temp_image_dir):
            try:
                shutil.rmtree(temp_image_dir)
            except Exception:
                pass

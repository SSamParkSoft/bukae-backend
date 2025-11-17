import logging
import os
from typing import Optional

from moviepy.editor import VideoFileClip

from .clip_utils import safe_close_clip, fit_clip_to_shorts
from .elements import create_watermark_clip
from .composition import compose_and_write_video

logger = logging.getLogger(__name__)

def apply_watermark(
    input_path: str,
    output_path: str,
    text: Optional[str] = None,
    font_path: Optional[str] = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf",
    preset: str = "medium",
    crf: int = 23,
    threads: int = 4,
):
    """입력 비디오에 텍스트 워터마크를 적용하여 새 비디오 파일을 생성합니다.
    """
    if text is None:
        text = os.getenv("DEFAULT_WATERMARK_TEXT", "Bookae")

    logger.info("워터마크 적용 중: %s", input_path)

    if not os.path.exists(input_path):
        logger.error("❌ apply_watermark: 입력 비디오 파일을 찾을 수 없습니다: %s", input_path)
        raise FileNotFoundError(f"입력 비디오 파일을 찾을 수 없습니다: {input_path}")

    base_clip: Optional[VideoFileClip] = None
    fitted_clip: Optional[VideoFileClip] = None
    watermark_clip = None

    try:
        # 원본 로드
        base_clip = VideoFileClip(input_path)

        # 숏폼 규격에 맞게 조정 — fit_clip_to_shorts 내부에서 예외가 발생할 수 있으니 처리
        try:
            fitted_clip = fit_clip_to_shorts(base_clip)
        except Exception as e:
            logger.exception("fit_clip_to_shorts 처리 중 오류 발생, 원본 clip 사용합니다: %s", e)
            # 실패 시 원본을 그대로 사용하되 fitted_clip에 base_clip 할당
            fitted_clip = base_clip

        # 워터마크 클립 생성 (fitted_clip.duration 사용)
        try:
            duration_for_wm = getattr(fitted_clip, "duration", None)
            if duration_for_wm is None:
                logger.warning("fitted_clip.duration을 가져오지 못했습니다. 기본 duration=0 사용")
                duration_for_wm = 0.0
            watermark_clip = create_watermark_clip(duration_for_wm, text, font_path)
            if not watermark_clip:
                logger.error("워터마크 클립 생성 실패")
                raise RuntimeError("워터마크 클립 생성에 실패했습니다.")
        except Exception:
            logger.exception("워터마크 클립 생성 중 예외 발생")
            raise

        # 합성 및 파일 출력 (예외는 상위로 던짐)
        try:
            compose_and_write_video(
                base_clip=fitted_clip,
                layers=[watermark_clip],
                output_path=output_path,
                preset=preset,
                crf=crf,
                threads=threads
            )
            logger.info("워터마크 적용 완료: %s", output_path)
        except Exception:
            logger.exception("compose_and_write_video 실행 중 오류 발생")
            raise

    finally:
        # 안전하게 열린 리소스 정리 (None 체크)
        try:
            if base_clip is not None:
                safe_close_clip(base_clip)
        except Exception:
            logger.exception("base_clip 정리 중 오류")

        try:
            if watermark_clip is not None:
                safe_close_clip(watermark_clip)
        except Exception:
            logger.exception("watermark_clip 정리 중 오류")

        try:
            # fitted_clip이 base_clip과 다른 객체면 닫아준다.
            if fitted_clip is not None and fitted_clip is not base_clip:
                safe_close_clip(fitted_clip)
        except Exception:
            logger.exception("fitted_clip 정리 중 오류")

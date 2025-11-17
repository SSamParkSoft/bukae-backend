import logging
import os
import tempfile
from typing import Optional, List, Dict, Union

from moviepy.editor import TextClip, ImageClip

from .clip_utils import clamp_time
from .video_constants import SHORTS_W, SHORTS_H, EPS

logger = logging.getLogger(__name__)


def make_text_clip_fallback(
    text: str,
    fontsize: int,
    duration: float,
    pos: Optional[tuple] = None,  # 위치 설정은 호출부에서 명확히 해주는 편이 안전합니다.
    font_path: Optional[str] = None,
) -> Union[TextClip, ImageClip]:
    """텍스트를 비디오 클립으로 생성하며, ImageMagick 실패 시 PIL로 대체합니다.

    MoviePy의 TextClip(ImageMagick 필요) 생성을 먼저 시도합니다. 실패할 경우,
    Pillow(PIL)를 사용하여 텍스트 이미지를 직접 그린 후 ImageClip으로 변환하는
    대체 방식을 사용합니다. 이 방식은 ImageMagick이 설치되지 않은 환경에서도
    텍스트 렌더링을 보장합니다.

    Args:
        text (str): 클립에 표시할 텍스트.
        fontsize (int): 텍스트의 글꼴 크기.
        duration (float): 클립의 지속 시간.
        pos (Optional[tuple], optional): (미사용) 호출부에서 위치 지정 권장.
        font_path (Optional[str], optional): 사용할 폰트 파일의 경로.
            None일 경우 시스템 기본 폰트를 사용합니다. Defaults to None.

    Returns:
        Union[TextClip, ImageClip]: 생성된 텍스트 비디오 클립.
            PIL 대체 방식 사용 시 ImageClip에 임시 파일 경로(`_temp_image_path`)가
            포함되므로, `safe_close_clip`으로 정리해야 합니다.
    """
    try:
        # TextClip에는 보통 ImageMagick이 필요합니다.
        font_arg = font_path if font_path else None
        txt = TextClip(
            text,
            fontsize=fontsize,
            font=font_arg,
            color='white',
            stroke_color='black',
            stroke_width=2
        )
        txt = txt.set_duration(duration)
        # 위치는 호출부에서 set_pos로 지정하는 것을 권장합니다.
        if pos:
            txt = txt.set_pos(pos)
        return txt
    except Exception as e:
        logger.warning(
            "TextClip 생성 실패 (ImageMagick 없거나 오류). PIL ImageClip 대체 방식으로 전환. 오류: %s", e
        )
        try:
            from PIL import Image, ImageDraw, ImageFont
        except ImportError as e2:
            logger.exception("PIL 사용 불가 및 TextClip 실패. 텍스트를 렌더링할 수 없습니다. %s", e2)
            raise

        # 폰트 로드, 실패 시 기본 폰트 사용
        try:
            pil_font = ImageFont.truetype(font_path, fontsize) if font_path and os.path.exists(font_path) else ImageFont.load_default()
        except Exception:
            pil_font = ImageFont.load_default()

        # 텍스트 bbox 계산
        dummy = Image.new("RGBA", (1, 1))
        draw = ImageDraw.Draw(dummy)
        bbox = draw.textbbox((0, 0), text, font=pil_font)
        w, h = bbox[2] - bbox[0], bbox[3] - bbox[1]

        # 패딩 포함 이미지 크기 계산
        padding = 20
        img_w, img_h = w + padding * 2, h + padding * 2

        img = Image.new("RGBA", (img_w, img_h), (0, 0, 0, 0))
        draw = ImageDraw.Draw(img)

        x, y = padding - bbox[0], padding - bbox[1]

        # 스트로크(외곽) 그리기
        stroke_range = 2
        for dx in range(-stroke_range, stroke_range + 1):
            for dy in range(-stroke_range, stroke_range + 1):
                draw.text((x + dx, y + dy), text, font=pil_font, fill=(0, 0, 0, 200))
        # 본문 텍스트
        draw.text((x, y), text, font=pil_font, fill=(255, 255, 255, 255))

        # 임시 파일로 저장 (delete=False 이므로 호출부에서 삭제 필요)
        with tempfile.NamedTemporaryFile(suffix=".png", delete=False) as tmp_file:
            tmp_file_path = tmp_file.name
            img.save(tmp_file_path, "PNG")

        clip = ImageClip(tmp_file_path).set_duration(duration)
        if pos:
            clip = clip.set_pos(pos)
        # safe_close_clip 등에서 삭제 가능하도록 경로 보관
        clip._temp_image_path = tmp_file_path
        return clip


def create_subtitle_clips(
    subtitles: List[Dict],
    video_duration: float,
    font_path: Optional[str]
) -> List[Union[TextClip, ImageClip]]:
    """자막 정보 리스트를 받아 MoviePy 클립 리스트를 생성합니다.

    편집 계획에 포함된 자막 정보(`subtitles`)를 순회하며, 각 자막에 대한
    텍스트 클립을 생성하여 리스트로 반환합니다.

    Args:
        subtitles (List[Dict]): 'text', 'start', 'end', 'style' 키를 포함하는
            자막 정보 딕셔너리의 리스트.
        video_duration (float): 자막 시간을 제한할 전체 비디오의 길이.
        font_path (Optional[str]): 자막 렌더링에 사용할 폰트 파일 경로.

    Returns:
        List[Union[TextClip, ImageClip]]: 생성된 모든 자막 클립의 리스트.
    """
    subtitle_clips = []
    # 하단 검은 바 높이 (슬라이드쇼와 동일하게 관리하세요)
    SUBTITLE_AREA_HEIGHT = 350

    for sub_info in subtitles:
        text = sub_info.get("text", "")
        if not text:
            continue

        start_time = clamp_time(sub_info.get("start", 0.0), video_duration) or 0.0
        end_time = clamp_time(sub_info.get("end", start_time + 2.0), video_duration) or (start_time + 2.0)
        duration = max(0.0, end_time - start_time)
        if duration <= 0:
            continue

        style = sub_info.get("style", "basic")
        fontsize = 96 if style == "highlight" else 72

        try:
            txt_clip = make_text_clip_fallback(
                text,
                fontsize=fontsize,
                duration=duration - EPS if duration > EPS else duration,
                font_path=font_path,
            )

            # 자막을 '하단 검은 바 내부'의 세로 중앙에 배치
            subtitle_center_y = SHORTS_H - int(SUBTITLE_AREA_HEIGHT / 2)
            txt_clip = txt_clip.set_start(start_time).set_pos(('center', subtitle_center_y)).set_duration(duration)

            subtitle_clips.append(txt_clip)
        except Exception:
            logger.exception("자막 클립 생성 실패: %s", text)
    return subtitle_clips


def create_overlay_clips(
    overlays: List[Dict],
    video_duration: float
) -> List[ImageClip]:
    """오버레이 정보 리스트를 받아 MoviePy 이미지 클립 리스트를 생성합니다.

    편집 계획에 포함된 오버레이 정보(`overlays`)를 순회하며, 이미지 오버레이에
    대한 클립을 생성하여 리스트로 반환합니다.

    Args:
        overlays (List[Dict]): 'type', 'path', 'start', 'end', 'pos' 키를
            포함하는 오버레이 정보 딕셔너리의 리스트.
        video_duration (float): 오버레이 시간을 제한할 전체 비디오의 길이.

    Returns:
        List[ImageClip]: 생성된 모든 오버레이 이미지 클립의 리스트.
    """
    overlay_clips = []
    for overlay_info in overlays:
        try:
            path = overlay_info.get("path", "")
            if overlay_info.get("type") == "image" and os.path.exists(path):
                s = clamp_time(overlay_info.get("start", 0.0), video_duration) or 0.0
                e = clamp_time(overlay_info.get("end", video_duration), video_duration) or video_duration
                dur = max(0.0, e - s)
                if dur <= 0:
                    continue
                
                pos = overlay_info.get("pos", ("center", "top"))
                img_clip = ImageClip(path).set_start(s).set_duration(dur).set_pos(pos)
                overlay_clips.append(img_clip)
        except Exception:
            logger.exception("오버레이 생성 실패: %s", overlay_info)
    return overlay_clips


def create_watermark_clip(
    duration: float,
    text: str,
    font_path: Optional[str],
    subtitle_area_height: int = 350,
    margin: int = 20,
    right_margin: int = 40,   # 오른쪽 여백 기본값을 늘림
    opacity: float = 0.6,
) -> Optional[Union[TextClip, ImageClip]]:
    """주어진 텍스트로 워터마크 비디오 클립을 생성합니다.

    변경점:
      - 오른쪽 여백을 별도 파라미터(right_margin)로 받아 기본값을 40px로 설정.
      - 워터마크가 너무 넓으면 화면에 맞게 축소.
      - 워터마크는 '하단 검은 바 내부'의 오른쪽 중앙에 배치됩니다.
    """
    try:
        fontsize = 48
        # 1. 위치 지정 없이 클립을 먼저 생성
        watermark_clip = make_text_clip_fallback(
            text,
            fontsize=fontsize,
            duration=duration,
            font_path=font_path,
        )

        # 2. 콘텐츠 영역 높이 계산
        content_area_h = SHORTS_H - subtitle_area_height

        # 2.5: 워터마크가 너무 넓으면 축소 (좌우 마진을 고려)
        max_w_for_wm = max(0, SHORTS_W - (margin + right_margin))
        if hasattr(watermark_clip, "w") and watermark_clip.w > max_w_for_wm:
            # 비율 유지하며 축소
            scale = max_w_for_wm / watermark_clip.w
            try:
                watermark_clip = watermark_clip.resize(scale)
            except Exception:
                # resize 실패 시 계속 진행 (대비)
                logger.debug("워터마크 리사이즈 실패, 원본 크기 사용")

        # 3. 워터마크를 '검은 바 내부'의 오른쪽 중앙에 위치시키기
        wm_x = SHORTS_W - watermark_clip.w - right_margin
        wm_y = content_area_h + int((subtitle_area_height - watermark_clip.h) / 2)

        # 4. 안전 클램프 (화면 밖으로 나가지 않도록)
        wm_x = max(margin, min(wm_x, SHORTS_W - watermark_clip.w - margin))
        wm_y = max(content_area_h, min(wm_y, SHORTS_H - watermark_clip.h - margin))

        watermark_clip = watermark_clip.set_pos((wm_x, wm_y)).set_opacity(opacity)
        return watermark_clip
    except Exception:
        logger.exception("워터마크 클립 생성 실패")
        return None

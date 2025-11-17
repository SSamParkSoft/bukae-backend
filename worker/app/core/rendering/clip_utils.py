import logging
import os
import tempfile
from typing import Optional, Union

import ffmpeg
from moviepy.editor import VideoFileClip, ImageClip, VideoClip
from moviepy.video.fx import crop as crop_fx

from .video_constants import SHORTS_W, SHORTS_H, EPS

logger = logging.getLogger(__name__)


def safe_close_clip(clip: Optional[Union[VideoClip, ImageClip]]):
    """MoviePy 클립의 메모리를 안전하게 해제하고 관련 임시 파일을 삭제합니다.

    클립 객체의 .close() 메서드를 호출하여 메모리를 해제합니다.
    만약 클립이 PIL을 통해 생성된 임시 이미지 파일을 참조하고 있다면
    (`_temp_image_path` 속성), 해당 파일도 함께 삭제합니다.

    Args:
        clip (Optional[Union[VideoClip, ImageClip]]): 닫을 MoviePy 클립 객체.
            None일 경우 아무 작업도 수행하지 않습니다.
    """
    try:
        if clip is None:
            return
        if hasattr(clip, "close"):
            clip.close()
        # 클립에 연결해둔 임시 이미지 경로 정리
        tmp_path = getattr(clip, "_temp_image_path", None)
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except Exception:
                logger.debug("임시 이미지 삭제 실패 %s", tmp_path)
    except Exception:
        logger.exception("클립을 닫는 중 오류 발생")


def clamp_time(val: Optional[float], max_t: float) -> Optional[float]:
    """시간 값을 [0, max_t - EPS] 범위로 안전하게 제한합니다.

    None이 입력되면 None을 반환합니다. 음수 값은 0으로, `max_t`를 초과하는
    값은 `max_t - EPS`로 조정하여 유효한 시간 범위를 보장합니다.

    Args:
        val (Optional[float]): 제한할 시간 값.
        max_t (float): 시간의 최대 한계값.

    Returns:
        Optional[float]: 조정된 시간 값.
    """
    if val is None:
        return None
    try:
        t = float(val)
    except (ValueError, TypeError):
        return None
    if t < 0:
        t = 0.0
    if t > max_t:
        t = max(0.0, max_t - EPS)
    if t >= max_t:
        t = max(0.0, max_t - EPS)
    return t


def fit_clip_to_shorts(clip: VideoFileClip, target_w: int = SHORTS_W, target_h: int = SHORTS_H) -> VideoFileClip:
    """비디오 클립을 세로 숏폼 규격(1080x1920)에 맞게 리사이즈 및 크롭합니다.

    클립의 비율을 유지하면서, 화면 손실을 최소화하는 방식으로 확대/축소 후
    중앙을 기준으로 목표 해상도에 맞게 잘라냅니다(Pan&Scan).

    Args:
        clip (VideoFileClip): 원본 비디오 클립.
        target_w (int, optional): 목표 너비. Defaults to SHORTS_W.
        target_h (int, optional): 목표 높이. Defaults to SHORTS_H.

    Returns:
        VideoFileClip: 숏폼 규격에 맞게 변환된 새로운 비디오 클립.
    """
    if clip.w == target_w and clip.h == target_h:
        return clip

    scale = max(target_w / clip.w, target_h / clip.h)
    new_w = int(round(clip.w * scale))
    new_h = int(round(clip.h * scale))
    clip_resized = clip.resize(newsize=(new_w, new_h))

    x_center = new_w // 2
    y_center = new_h // 2
    clipped = crop_fx.crop(
        clip_resized,
        width=target_w,
        height=target_h,
        x_center=x_center,
        y_center=y_center,
    )
    if clip_resized is not clipped and clip_resized is not clip:
        try:
            clip_resized.close()
        except Exception:
            pass
    return clipped


def rewrap_video(video_path: str) -> Optional[str]:
    """비디오 타임스탬프 오류 수정을 위해 파일을 복사하여 rewrap을 시도합니다.

    ffmpeg를 사용하여 비디오 스트림을 재인코딩 없이 컨테이너에 다시 담습니다.
    이 과정은 일부 비디오 파일에서 발생할 수 있는 부정확한 타임스탬프 문제를
    해결하는 데 도움이 될 수 있습니다.

    Args:
        video_path (str): rewrap을 시도할 원본 비디오 파일 경로.

    Returns:
        Optional[str]: 성공 시 생성된 임시 파일의 경로를 반환합니다.
            이 파일은 사용 후 반드시 수동으로 삭제해야 합니다.
            실패 시 None을 반환합니다.
    """
    logger.info("타임스탬프 수정을 위해 rewrap 시도: %s", video_path)
    temp_rewrapped = None
    try:
        tmp = tempfile.NamedTemporaryFile(suffix=".mp4", delete=False)
        temp_rewrapped = tmp.name
        tmp.close()
        (
            ffmpeg
            .input(video_path)
            .output(temp_rewrapped, c='copy', fflags='+genpts', avoid_negative_ts='1')
            .overwrite_output()
            .run(quiet=True)
        )
        logger.info("Rewrap 성공. 임시 파일: %s", temp_rewrapped)
        return temp_rewrapped
    except Exception as e:
        logger.warning("Rewrap 실패, 원본 파일을 사용합니다. 오류: %s", e)
        if temp_rewrapped and os.path.exists(temp_rewrapped):
            try:
                os.remove(temp_rewrapped)
            except Exception:
                pass
        return None

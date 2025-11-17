import logging
from typing import List

from moviepy.editor import (
    VideoFileClip,
    CompositeVideoClip,
    concatenate_videoclips,
)

from .clip_utils import safe_close_clip, clamp_time, fit_clip_to_shorts
from .video_constants import MAX_DURATION, SHORTS_W, SHORTS_H, EPS

logger = logging.getLogger(__name__)


def create_final_video_clip(
    original_video: VideoFileClip,
    clip_infos: List[dict],
) -> VideoFileClip:
    """편집 계획의 클립 정보에 따라 원본 비디오를 잘라 붙여 베이스 클립을 생성합니다.

    `clip_infos`에 명시된 시작/종료 시간에 따라 원본 비디오에서 여러 개의
    서브클립을 추출합니다. 이 서브클립들을 숏폼 규격에 맞게 조정한 후,
    하나의 비디오 클립으로 이어붙여 반환합니다.

    Args:
        original_video (VideoFileClip): 편집의 기반이 될 원본 비디오 클립.
        clip_infos (List[dict]): 컷 편집 정보가 담긴 딕셔너리의 리스트.
            각 딕셔너리는 'start'와 'end' 키를 가질 수 있습니다.

    Returns:
        VideoFileClip: 모든 서브클립이 합쳐진 최종 베이스 비디오 클립.
    """
    final_clips = []
    created_clips_to_close = []
    source_duration = original_video.duration

    def clamp_source(t):
        return clamp_time(t, source_duration)

    for clip_info in clip_infos:
        start_time = clamp_source(clip_info.get("start", 0.0))
        end_time = clamp_source(clip_info.get("end", source_duration))

        if end_time is not None and start_time is not None and end_time <= start_time:
            logger.warning("길이가 0 이하인 클립은 건너뜁니다: start=%s end=%s", start_time, end_time)
            continue

        sub = original_video.subclip(start_time, end_time)
        if sub.audio:
            try:
                sub = sub.set_audio(sub.audio.set_duration(max(0, sub.duration - EPS)))
            except Exception:
                logger.debug("서브클립 오디오 길이 설정 실패")

        sub_fitted = fit_clip_to_shorts(sub, target_w=SHORTS_W, target_h=SHORTS_H)
        if sub is not sub_fitted:
            safe_close_clip(sub)
        final_clips.append(sub_fitted)
        created_clips_to_close.append(sub_fitted)

    if not final_clips:
        fitted_original = fit_clip_to_shorts(original_video, target_w=SHORTS_W, target_h=SHORTS_H)
        final_clips = [fitted_original]
        created_clips_to_close.append(fitted_original)

    final_video = concatenate_videoclips(final_clips, method="compose") if len(final_clips) > 1 else final_clips[0]
    
    # 중간 클립들 메모리 해제
    for clip in created_clips_to_close:
        if clip != final_video:
            safe_close_clip(clip)

    return final_video


def compose_and_write_video(
    base_clip: VideoFileClip,
    layers: List,
    output_path: str,
    preset: str,
    crf: int,
    threads: int,
):
    """베이스 클립에 추가 레이어들을 합성하여 최종 비디오 파일을 출력합니다.

    주어진 베이스 비디오 클립 위에 자막, 오버레이, 워터마크 등 추가적인
    레이어 클립들을 합성(composite)하고, 최종 결과물을 지정된 경로에
    비디오 파일로 인코딩하여 저장합니다.

    Args:
        base_clip (VideoFileClip): 편집의 기반이 되는 베이스 비디오 클립.
        layers (List): 베이스 클립 위에 추가될 모든 MoviePy 클립(자막 등)의 리스트.
        output_path (str): 최종 결과물이 저장될 경로.
        preset (str): FFmpeg 인코딩 프리셋 (e.g., "medium", "fast").
        crf (int): FFmpeg CRF(Constant Rate Factor) 값. 낮을수록 고화질.
        threads (int): 인코딩에 사용할 CPU 스레드 수.
    """
    result = None
    try:
        final_duration = base_clip.duration
        if final_duration > MAX_DURATION:
            logger.info("최종 비디오를 %.3fs로 자릅니다.", MAX_DURATION)
            base_clip = base_clip.subclip(0, MAX_DURATION - EPS)

        all_layers = [base_clip] + layers
        result = CompositeVideoClip(all_layers)
        safe_dur = min(result.duration, MAX_DURATION - EPS)
        result = result.set_duration(max(0.0, safe_dur))

        if result.audio:
            try:
                result = result.set_audio(result.audio.set_duration(result.duration))
            except Exception:
                logger.debug("오디오 길이 설정 실패")

        if result.w != SHORTS_W or result.h != SHORTS_H:
            logger.info("최종 결과물을 %dx%d로 리사이즈합니다.", SHORTS_W, SHORTS_H)
            result = fit_clip_to_shorts(result, target_w=SHORTS_W, target_h=SHORTS_H)

        logger.info("최종 비디오를 %s에 저장합니다.", output_path)
        try:
            result.write_videofile(
                output_path,
                codec='libx264',
                audio_codec='aac',
                threads=threads,
                preset=preset,
                ffmpeg_params=["-avoid_negative_ts", "1", "-movflags", "+faststart", "-crf", str(crf)],
                verbose=True,
                logger='bar'
            )
        except AttributeError as e:
            if "'NoneType' object has no attribute 'stdout'" in str(e):
                logger.warning("⚠️ [render_video] 오디오 스트림을 찾을 수 없습니다 — 오디오 없이 내보냅니다.")
                result.write_videofile(
                    output_path,
                    codec="libx264",
                    audio=False,
                    threads=threads,
                    preset=preset,
                    ffmpeg_params=["-avoid_negative_ts", "1", "-movflags", "+faststart", "-crf", str(crf)],
                    verbose=True,
                    logger='bar'
                )
            else:
                raise
    finally:
        # result는 CompositeVideoClip이므로 내부 클립들을 닫지 않음.
        # 개별 생성된 클립은 호출 측에서 관리.
        if result:
            safe_close_clip(result)

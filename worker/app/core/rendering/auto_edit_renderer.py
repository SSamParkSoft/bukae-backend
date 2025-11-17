import logging
import os
from typing import Optional, Dict

from moviepy.editor import VideoFileClip

from .video_constants import MAX_DURATION
from .clip_utils import safe_close_clip, rewrap_video
from .elements import create_subtitle_clips, create_overlay_clips
from .composition import create_final_video_clip, compose_and_write_video

logger = logging.getLogger(__name__)

def render_video_from_plan(
    editing_plan: Dict,
    original_video_path: str,
    output_path: str,
    rewrap: bool = False,
    font_path: Optional[str] = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf",
    preset: str = "medium",
    crf: int = 23,
    threads: int = 4,
) -> str:
    """
    LLM이 생성한 편집 계획(editing_plan)에 따라 비디오 렌더링 과정을 총괄합니다.
    """
    logger.info("render_video_from_plan 시작. load_path=%s rewrap=%s", original_video_path, rewrap)
    
    temp_rewrapped_path = None
    load_path = original_video_path
    if rewrap:
        temp_rewrapped_path = rewrap_video(original_video_path)
        if temp_rewrapped_path:
            load_path = temp_rewrapped_path

    original_video = None
    base_video_clip = None
    created_clips = []

    try:
        original_video = VideoFileClip(load_path)
        logger.info("원본 비디오 정보: %.3fs, %dx%d", original_video.duration, original_video.w, original_video.h)

        clip_infos = editing_plan.get("clips", [])
        base_video_clip = create_final_video_clip(original_video, clip_infos)
        created_clips.append(base_video_clip)
        
        video_duration = base_video_clip.duration
        logger.info("베이스 비디오 클립 생성 완료. 길이: %.3fs", video_duration)

        subtitle_clips = create_subtitle_clips(editing_plan.get("subtitles", []), video_duration, font_path)
        created_clips.extend(subtitle_clips)
        
        overlay_clips = create_overlay_clips(editing_plan.get("overlays", []), video_duration)
        created_clips.extend(overlay_clips)
        
        logger.info("자막 %d개, 오버레이 %d개 클립 생성 완료.", len(subtitle_clips), len(overlay_clips))

        layers = subtitle_clips + overlay_clips
        compose_and_write_video(
            base_clip=base_video_clip,
            layers=layers,
            output_path=output_path,
            preset=preset,
            crf=crf,
            threads=threads,
        )

    finally:
        for clip in created_clips:
            safe_close_clip(clip)
        
        safe_close_clip(original_video)

        if temp_rewrapped_path and os.path.exists(temp_rewrapped_path):
            try:
                os.remove(temp_rewrapped_path)
                logger.info("임시 rewrap 파일 삭제: %s", temp_rewrapped_path)
            except Exception:
                logger.debug("임시 rewrap 파일 삭제 실패: %s", temp_rewrapped_path)

    logger.info("비디오 렌더링 완료: %s", output_path)
    return output_path

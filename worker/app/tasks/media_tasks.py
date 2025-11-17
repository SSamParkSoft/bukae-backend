import logging
import os
import shutil
import tempfile
import requests
from app.celery import celery_app
from app.clients.storage_client import upload_to_firebase
from app.core.rendering.auto_create_renderer import create_slideshow_from_images_and_audio
from app.core.rendering.auto_edit_renderer import render_video_from_plan
from .base_task import PipelineTask

logger = logging.getLogger(__name__)

# --- 공용 태스크 ---

@celery_app.task(name="media.cleanup_temp_dir", base=PipelineTask)
def cleanup_temp_dir(data: dict):
    """워크플로우의 마지막에 임시 디렉토리를 정리합니다."""
    logger.info(f"TASK START: cleanup_temp_dir received data: {data}")
    temp_dir = data.get("temp_dir")
    if temp_dir and os.path.exists(temp_dir):
        try:
            shutil.rmtree(temp_dir)
            logger.info(f"MEDIA-TASK: Cleaned up temp directory {temp_dir} for job {data.get('job_id')}")
        except Exception as e:
            logger.error(f"MEDIA-TASK: Failed to cleanup temp directory {temp_dir}: {e}")
    return data

# --- Auto Create 파이프라인용 미디어 태스크 ---

@celery_app.task(name="media.prepare_create_workspace", base=PipelineTask)
def prepare_create_workspace(data: dict) -> dict:
    """영상 생성을 위한 임시 작업 공간을 준비합니다."""
    logger.info(f"TASK START: prepare_create_workspace received data: {data}")
    job_id = data.get("job_id")
    logger.info(f"MEDIA-TASK: Preparing workspace for job {job_id}")
    
    # Use a shared workspace directory instead of the system's temp
    workspace_base = "/workspace" 
    temp_dir = os.path.join(workspace_base, job_id)
    os.makedirs(temp_dir, exist_ok=True) # Create the job-specific directory

    data["temp_dir"] = temp_dir
    data["audio_path"] = os.path.join(temp_dir, f"{job_id}.mp3")
    data["final_video_path"] = os.path.join(temp_dir, f"{job_id}.mp4")
    data["status_update"] = "상품 정보를 분석 중입니다..."
    return data

@celery_app.task(name="media.render_slideshow", base=PipelineTask)
def render_slideshow(data: dict) -> dict:
    """이미지와 오디오를 사용하여 슬라이드쇼 비디오를 렌더링합니다."""
    logger.info(f"TASK START: render_slideshow received data: {data}")
    logger.info(f"MEDIA-TASK: Rendering slideshow for job {data.get('job_id')}")
    create_slideshow_from_images_and_audio(
        image_urls=data.get("source_image_urls"),
        audio_path=data.get("audio_path"),
        output_path=data.get("final_video_path")
    )
    data["status_update"] = "완성된 영상을 업로드 중입니다..."
    return data

@celery_app.task(name="media.upload_final_video", base=PipelineTask)
def upload_final_video(data: dict) -> dict:
    """완성된 비디오를 스토리지에 업로드합니다."""
    logger.info(f"TASK START: upload_final_video received data: {data}")
    job_id = data.get("job_id")
    final_video_path = data.get("final_video_path")
    logger.info(f"MEDIA-TASK: Uploading final video for job {job_id}")
    
    result_url = upload_to_firebase(final_video_path, f"generated_videos/{job_id}.mp4")
    data["result_video_url"] = result_url
    # This is the second to last step, clear the status update for the finalizer
    data["status_update"] = ""
    return data

# --- Auto Edit 파이프라인용 미디어 태스크 ---

@celery_app.task(name="media.download_source_video", base=PipelineTask)
def download_source_video(data: dict) -> dict:
    """편집할 원본 비디오를 다운로드하고 작업 공간을 준비합니다."""
    logger.info(f"TASK START: download_source_video received data: {data}")
    job_id = data.get("job_id")
    source_video_url = data.get("source_video_url")
    logger.info(f"MEDIA-TASK: Downloading source video for job {job_id}")
    
    temp_dir = tempfile.mkdtemp()
    raw_video_path = os.path.join(temp_dir, f"{job_id}_raw.mp4")
    
    r = requests.get(source_video_url, stream=True)
    r.raise_for_status()
    with open(raw_video_path, "wb") as f:
        shutil.copyfileobj(r.raw, f)
        
    data["temp_dir"] = temp_dir
    data["raw_video_path"] = raw_video_path
    data["final_video_path"] = os.path.join(temp_dir, f"{job_id}_final.mp4")
    data["status_update"] = "음성을 텍스트로 변환 중입니다..."
    return data

@celery_app.task(name="media.render_edited_video", base=PipelineTask)
def render_edited_video(data: dict) -> dict:
    """편집 계획에 따라 비디오를 렌더링합니다."""
    logger.info(f"TASK START: render_edited_video received data: {data}")
    logger.info(f"MEDIA-TASK: Rendering edited video for job {data.get('job_id')}")
    render_video_from_plan(
        editing_plan=data.get("editing_plan"),
        original_video_path=data.get("raw_video_path"),
        output_path=data.get("final_video_path")
    )
    data["status_update"] = "완성된 영상을 업로드 중입니다..."
    return data


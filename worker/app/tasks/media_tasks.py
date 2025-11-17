import logging
import os
import shutil
from app.celery import celery_app
from app.clients.storage_client import upload_to_firebase
from app.core.rendering.auto_create_renderer import create_video_from_image_audio_pairs
from .base_task import PipelineTask

logger = logging.getLogger(__name__)

# --- 공용 태스크 ---

@celery_app.task(name="media.cleanup_temp_dir", base=PipelineTask)
def cleanup_temp_dir(data: dict):
    """워크플로우의 마지막에 임시 디렉토리를 정리합니다."""
    logger.info(f"태스크 시작: cleanup_temp_dir 데이터 수신: {data}")
    temp_dir = data.get("temp_dir")
    if temp_dir and os.path.exists(temp_dir):
        try:
            shutil.rmtree(temp_dir)
            logger.info(f"미디어 태스크: Job {data.get('job_id')}의 임시 디렉토리 정리 완료: {temp_dir}")
        except Exception as e:
            logger.error(f"미디어 태스크: 임시 디렉토리 정리 실패 {temp_dir}: {e}")
    return data

# --- Auto Create 파이프라인용 미디어 태스크 ---

@celery_app.task(name="media.prepare_create_workspace", base=PipelineTask)
def prepare_create_workspace(data: dict) -> dict:
    """영상 생성을 위한 임시 작업 공간을 준비합니다."""
    logger.info(f"태스크 시작: prepare_create_workspace 데이터 수신: {data}")
    job_id = data.get("job_id")
    logger.info(f"미디어 태스크: Job {job_id}의 작업 공간 준비 중")
    
    # Use a shared workspace directory instead of the system's temp
    workspace_base = "/workspace" 
    temp_dir = os.path.join(workspace_base, job_id)
    os.makedirs(temp_dir, exist_ok=True) # Create the job-specific directory

    data["temp_dir"] = temp_dir
    data["final_video_path"] = os.path.join(temp_dir, f"{job_id}.mp4")
    data["status_update"] = "영상 음성을 생성 중입니다..."
    return data

@celery_app.task(name="media.render_slideshow", base=PipelineTask)
def render_slideshow(data: dict) -> dict:
    """이미지와 개별 오디오 클립을 사용하여 비디오를 렌더링합니다."""
    logger.info(f"태스크 시작: render_slideshow 데이터 수신: {data}")
    
    create_video_from_image_audio_pairs(
        image_script_pairs=data.get("imageScriptPairs"),
        audio_paths=data.get("audio_paths"),
        output_path=data.get("final_video_path")
    )
    data["status_update"] = "완성된 영상을 업로드 중입니다..."
    return data

@celery_app.task(name="media.upload_final_video", base=PipelineTask)
def upload_final_video(data: dict) -> dict:
    """완성된 비디오를 스토리지에 업로드합니다."""
    logger.info(f"태스크 시작: upload_final_video 데이터 수신: {data}")
    job_id = data.get("job_id")
    final_video_path = data.get("final_video_path")
    logger.info(f"미디어 태스크: Job {job_id}의 최종 비디오 업로드 중")
    
    result_url = upload_to_firebase(final_video_path, f"generated_videos/{job_id}.mp4")
    data["result_video_url"] = result_url
    # This is the second to last step, clear the status update for the finalizer
    data["status_update"] = ""
    return data


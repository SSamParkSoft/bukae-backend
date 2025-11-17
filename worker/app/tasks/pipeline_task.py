import logging
from celery import chain
from app.celery import celery_app
from app.api_client import ApiClient
from .media_tasks import (
    prepare_create_workspace,
    render_slideshow,
    upload_final_video,
    download_source_video,
    render_edited_video,
    cleanup_temp_dir
)
from .ai_tasks import (
    generate_script,
    generate_audio,
    transcribe_audio,
    generate_editing_plan
)
from .base_task import PipelineTask

logger = logging.getLogger(__name__)


@celery_app.task(name="app.tasks.pipeline_task.start_pipeline")
def start_pipeline(initial_data: dict):
    """
    Bridge로부터 호출되어 전체 워크플로우를 시작하는 진입점 태스크.
    """
    logger.info(f"TASK START: start_pipeline received data: {initial_data}")
    job_id = initial_data.get("jobId")
    job_type = initial_data.get("jobType")
    
    # Celery 태스크에 전달할 초기 데이터 구조 통일
    data = {
        "job_id": job_id,
        "jobType": job_type,
        "product_info": initial_data.get("productInfo"),
        "source_image_urls": initial_data.get("sourceImageUrls"),
        "source_video_url": initial_data.get("sourceVideoUrl"),
    }

    logger.info(f"PIPELINE: Starting pipeline for job {job_id} with type {job_type}")

    if job_type == "AUTO_CREATE_VIDEO_FROM_DATA":
        workflow = chain(
            prepare_create_workspace.s(data).set(queue='media_tasks'),
            generate_script.s().set(queue='ai_tasks'),
            generate_audio.s().set(queue='ai_tasks'),
            render_slideshow.s().set(queue='media_tasks'),
            upload_final_video.s().set(queue='media_tasks'),
            FinalizeTask.s().set(queue='pipeline')
        )
    elif job_type == "AUTO_EDIT_UPLOADED_VIDEO":
        workflow = chain(
            download_source_video.s(data).set(queue='media_tasks'),
            transcribe_audio.s().set(queue='ai_tasks'),
            generate_editing_plan.s().set(queue='ai_tasks'),
            render_edited_video.s().set(queue='media_tasks'),
            upload_final_video.s().set(queue='media_tasks'),
            FinalizeTask.s().set(queue='pipeline')
        )
    else:
        logger.error(f"Unknown job type: {job_type}")
        return

    workflow.apply_async()


@celery_app.task(name="pipeline.finalize", base=PipelineTask)
def FinalizeTask(data: dict):
    """워크플로우의 마지막을 처리하는 태스크 (성공 및 정리)"""
    logger.info(f"TASK START: FinalizeTask received data: {data}")
    job_id = data.get("job_id")
    result_url = data.get("result_video_url")
    
    # 1. 최종 상태를 'COMPLETED'로 업데이트
    ApiClient().update_studio_job_status(job_id, "COMPLETED", result_video_url=result_url)
    logger.info(f"PIPELINE: Job {job_id} completed successfully. Result URL: {result_url}")
    
    # 2. 임시 디렉토리 정리 태스크 호출
    cleanup_temp_dir.delay(data)
    
    return data

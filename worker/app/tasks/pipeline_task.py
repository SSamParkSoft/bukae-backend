import logging
from celery import chain
from app.celery import celery_app
from app.api_client import ApiClient
from .media_tasks import (
    prepare_create_workspace,
    render_slideshow,
    upload_final_video,
    cleanup_temp_dir
)
from .ai_tasks import (
    generate_audios
)
from .base_task import PipelineTask

logger = logging.getLogger(__name__)


@celery_app.task(name="app.tasks.pipeline_task.start_pipeline")
def start_pipeline(initial_data: dict):
    """
    Bridge로부터 호출되어 전체 워크플로우를 시작하는 진입점 태스크.
    """
    logger.info(f"태스크 시작: start_pipeline 데이터 수신: {initial_data}")
    job_id = initial_data.get("jobId")
    job_type = initial_data.get("jobType")
    
    # Celery 태스크에 전달할 초기 데이터 구조 통일
    data = {
        "job_id": job_id,
        "jobType": job_type,
        "productId": initial_data.get("productId"),
        "imageScriptPairs": initial_data.get("imageScriptPairs"),
    }

    logger.info(f"파이프라인: Job {job_id} (타입: {job_type})에 대한 파이프라인을 시작합니다.")

    if job_type == "AUTO_CREATE_VIDEO_FROM_DATA":
        workflow = chain(
            prepare_create_workspace.s(data).set(queue='media_tasks'),
            generate_audios.s().set(queue='ai_tasks'),
            render_slideshow.s().set(queue='media_tasks'),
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
    logger.info(f"태스크 시작: FinalizeTask 데이터 수신: {data}")
    job_id = data.get("job_id")
    result_url = data.get("result_video_url")
    
    # 1. 최종 상태를 'COMPLETED'로 업데이트하는 이벤트를 발행합니다.
    ApiClient().send_job_status_update_event(job_id, "COMPLETED", result_video_url=result_url)
    logger.info(f"파이프라인: Job {job_id} 완료 이벤트가 발행되었습니다. 결과 URL: {result_url}")
    
    # 2. 임시 디렉토리 정리 태스크 호출
    cleanup_temp_dir.delay(data)
    
    return data

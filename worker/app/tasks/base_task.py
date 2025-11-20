import logging
from app.celery import celery_app
from app.api_client import ApiClient

logger = logging.getLogger(__name__)

class PipelineTask(celery_app.Task):
    """
    상태 업데이트 및 에러 핸들링을 위한 커스텀 태스크 클래스
    """
    def on_success(self, retval, task_id, args, kwargs):
        """태스크 체인의 각 단계가 성공할 때마다 호출됩니다."""
        # 태스크가 아무것도 반환하지 않을 경우(retval=None), 이전 태스크의 결과(args[0])를 사용
        data = retval if retval is not None else args[0]
        job_id = data.get("job_id")
        status_update = data.get("status_update")
        if job_id and status_update:
            ApiClient().send_job_status_update_event(job_id, "PROCESSING", progress_detail=status_update)
            logger.info(f"파이프라인: Job {job_id} 상태 업데이트: {status_update}")

    def on_failure(self, exc, task_id, args, kwargs, einfo):
        """태스크 체인 중 하나라도 실패하면 호출됩니다."""
        # args[0]에 이전 태스크의 결과(retval)가 담겨있음
        if args and isinstance(args[0], dict):
            job_id = args[0].get("job_id")
            if job_id:
                error_message = f"Task {self.name} failed: {exc}"
                logger.error(f"PIPELINE: Job {job_id} failed at task {self.name}. Reason: {exc}", exc_info=True)
                
                # 1. API(이벤트 발행) 실패가 전체 로직을 중단시키지 않도록 예외 처리
                try:
                    ApiClient().send_job_status_update_event(job_id, "FAILED", error_message=error_message)
                except Exception as api_exc:
                    logger.critical(
                        f"CRITICAL: Job {job_id}의 실패 상태 업데이트 이벤트 발행조차 실패했습니다. API 서버 또는 RabbitMQ 확인 필요. 원인: {api_exc}",
                        exc_info=True
                    )
                
                # 2. 실패 시 임시 디렉토리 정리 (결과를 무시하는 것이 안전)
                celery_app.send_task('media.cleanup_temp_dir', args=[args[0]], ignore_result=True)


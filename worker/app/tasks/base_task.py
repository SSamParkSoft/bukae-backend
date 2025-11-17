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
            ApiClient().update_studio_job_status(job_id, "PROCESSING", status_update)
            logger.info(f"PIPELINE: Updated status for job {job_id}: {status_update}")

    def on_failure(self, exc, task_id, args, kwargs, einfo):
        """태스크 체인 중 하나라도 실패하면 호출됩니다."""
        # args[0]에 이전 태스크의 결과(retval)가 담겨있음
        if args and isinstance(args[0], dict):
            job_id = args[0].get("job_id")
            if job_id:
                error_message = f"Task {self.name} failed: {exc}"
                ApiClient().update_studio_job_status(job_id, "FAILED", error_message)
                logger.error(f"PIPELINE: Job {job_id} failed at task {self.name}. Reason: {exc}", exc_info=True)
                # 실패 시 임시 디렉토리 정리 (순환 참조 방지를 위해 태스크 이름으로 호출)
                celery_app.send_task('media.cleanup_temp_dir', args=[args[0]])

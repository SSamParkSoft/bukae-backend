from pydantic import ValidationError

from src.celery_app import app
from src.config import config
from src.dtos import VideoJobPayload, EncodingRequest
from src.logger import get_logger
from src.tasks.pipeline import execute_video_pipeline
from src.tasks.status_workflow import update_status_task

# ---------------------------------------------------------------------------
# [Task] 사용자 편집 비디오 워크플로우
# ---------------------------------------------------------------------------
@app.task(
    name='tasks.process_user_video', 
    bind=True, 
    max_retries=3, 
    default_retry_delay=60,
    acks_late=True,
    prefetch_multiplier=1
)
def process_user_video(self, data: dict):
    """
    [Task] 사용자 편집 영상 처리
    - JobType: USER_EDIT_VIDEO
    """
    task_logger = get_logger(__name__, job_id="USER_INIT")

    def dispatch_status(task_id, status, msg, progress=0, video_url=None, error_msg=None):
        payload = {
            "jobId": task_id,
            "status": status,
            "msg": msg,
            "progress": progress,
            "videoUrl": video_url,
            "error": error_msg
        }
        update_status_task.apply_async(args=[payload], queue=config.INTERNAL_STATUS_QUEUE_NAME)

    try:
        try:
            if "encodingRequest" in data:
                 if "jobType" in data:
                    root = VideoJobPayload(**data)
                    request_dto = root.encodingRequest
                 else:
                    request_dto = EncodingRequest(**data["encodingRequest"])
            else:
                 request_dto = EncodingRequest(**data)

            task_id = request_dto.videoId
            task_logger = get_logger(__name__, job_id=task_id)
            task_logger.info(f"👤 [User] 작업 시작 - ID: {task_id}")

        except ValidationError as ve:
            task_logger.error(f"❌ [User] 데이터 파싱 실패: {ve}", exc_info=True)
            return "INVALID_PAYLOAD"

        # 여기서 사용자 전용 유효성 검사 추가 가능 (예: 비디오 URL 접근 권한 체크)

        return execute_video_pipeline(self, task_id, request_dto, task_logger, dispatch_status)

    except Exception as e:
        task_logger.error(f"❌ [User] 시스템 에러: {e}", exc_info=True)
        return "SYSTEM_ERROR"

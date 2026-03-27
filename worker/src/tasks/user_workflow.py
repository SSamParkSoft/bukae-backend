from pydantic import ValidationError
from celery.exceptions import Retry

from src.celery_app import app
from src.config import config
from src.dtos import VideoJobPayload, EncodingRequest
from src.logger import get_logger
from src.services.notification import JobStatus
from src.tasks.pipeline import execute_video_pipeline
from src.tasks.status_workflow import update_status_task

# ---------------------------------------------------------------------------
# 사용자 편집 비디오 워크플로우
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
    사용자 편집 영상 처리 태스크
    JobType: USER_EDIT_VIDEO
    """
    def extract_task_id(payload: dict) -> str | None:
        if not isinstance(payload, dict):
            return None

        raw_request = payload.get("encodingRequest") if isinstance(payload.get("encodingRequest"), dict) else payload
        raw_task_id = raw_request.get("videoId")
        return str(raw_task_id) if raw_task_id else None

    task_id = extract_task_id(data)
    task_logger = get_logger(__name__, job_id=task_id or "USER_INIT")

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
        if "encodingRequest" in data:
             if "jobType" in data:
                root = VideoJobPayload(**data)
                request_dto = root.encodingRequest
             else:
                request_dto = EncodingRequest(**data["encodingRequest"])
        else:
             request_dto = EncodingRequest(**data)

        task_id = str(request_dto.videoId)
        task_logger = get_logger(__name__, job_id=task_id)
        task_logger.info(f"👤 [User] 작업 시작 - ID: {task_id}")

        # 여기서 사용자 전용 유효성 검사 추가 가능 (예: 비디오 URL 접근 권한 체크)
        return execute_video_pipeline(self, task_id, request_dto, task_logger, dispatch_status)

    except ValidationError as ve:
        task_logger.error(f"❌ [User] 데이터 파싱 실패: {ve}", exc_info=True)
        if task_id:
            dispatch_status(task_id, JobStatus.FAILED.value, "작업 요청 형식 오류", error_msg=str(ve))
        return "INVALID_PAYLOAD"

    except Retry:
        raise

    except Exception as e:
        task_logger.error(f"❌ [User] 시스템 에러: {e}", exc_info=True)
        if task_id:
            dispatch_status(task_id, JobStatus.FAILED.value, "작업 실패 (시스템 오류)", error_msg=str(e))
        raise

from pydantic import ValidationError

from src.celery_app import app
from src.config import config
from src.dtos import VideoJobPayload, EncodingRequest
from src.logger import get_logger
from src.tasks.pipeline import execute_video_pipeline
from src.tasks.status_workflow import update_status_task

# ---------------------------------------------------------------------------
# [Task] 자동 생성 비디오 워크플로우
# ---------------------------------------------------------------------------
@app.task(
    name='tasks.process_auto_video', 
    bind=True, 
    max_retries=3, 
    default_retry_delay=60,
    acks_late=True,
    prefetch_multiplier=1
)
def process_auto_video(self, data: dict):
    """
    [Task] 자동 생성 영상 처리
    - JobType: AUTO_CREATE_VIDEO_FROM_DATA
    """
    # 0. 로거 초기화
    task_logger = get_logger(__name__, job_id="AUTO_INIT")

    # Helper for status update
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
        # 1. Parsing
        try:
            # 호환성 로직: encodingRequest로 감싸져 있거나 raw로 올 수 있음
            if "encodingRequest" in data:
                # VideoJobPayload wrapper or just dict wrapper
                if "jobType" in data:
                    root = VideoJobPayload(**data)
                    request_dto = root.encodingRequest
                else:
                    # Legacy wrapper
                    request_dto = EncodingRequest(**data["encodingRequest"])
            else:
                # Raw
                request_dto = EncodingRequest(**data)
                
            task_id = request_dto.videoId
            task_logger = get_logger(__name__, job_id=task_id)
            task_logger.info(f"🤖 [Auto] 작업 시작 - ID: {task_id}")

        except ValidationError as ve:
            task_logger.error(f"❌ [Auto] 데이터 파싱 실패: {ve}", exc_info=True)
            return "INVALID_PAYLOAD"

        # 2. Pipeline Execution
        return execute_video_pipeline(self, task_id, request_dto, task_logger, dispatch_status)

    except Exception as e:
        task_logger.error(f"❌ [Auto] 시스템 에러: {e}", exc_info=True)
        return "SYSTEM_ERROR"

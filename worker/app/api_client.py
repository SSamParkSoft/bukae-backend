import os
import requests
from dotenv import load_dotenv
import logging
from app.celery import celery_app
import uuid

logger = logging.getLogger(__name__)
load_dotenv()

API_SERVER_URL = os.getenv("API_SERVER_URL")
if not API_SERVER_URL:
    raise ValueError("API_SERVER_URL 환경 변수가 설정되지 않았습니다.")

# RabbitMQ-related constants
RABBITMQ_EXCHANGE_NAME = os.getenv("RABBITMQ_EXCHANGE_NAME", "bookae.exchange")
WORKER_STATUS_UPDATE_ROUTING_KEY = "worker.status.update"


class ApiClient:
    def __init__(self):
        self.api_server_url = API_SERVER_URL

    def send_job_status_update_event(self, job_id: uuid.UUID, status: str, progress_detail: str = None, result_video_url: str = None, error_message: str = None):
        """
        StudioJob의 상태를 RabbitMQ 이벤트로 발행합니다.
        """
        logger.info(f"이벤트 발행: Job {job_id}의 상태를 {status}로 업데이트합니다.")
        try:
            payload = {
                "jobId": str(job_id),
                "status": status,
                "progressDetail": progress_detail,
                "resultVideoUrl": result_video_url,
                "errorMessage": error_message,
            }
            # Filter out None values from payload
            payload = {k: v for k, v in payload.items() if v is not None}

            with celery_app.producer_pool.acquire(block=True) as producer:
                producer.publish(
                    body=payload,
                    exchange=RABBITMQ_EXCHANGE_NAME,
                    routing_key=WORKER_STATUS_UPDATE_ROUTING_KEY,
                    serializer='json',
                    retry=True,
                )
            logger.info(f"Job {job_id} 상태 업데이트 이벤트 발행 성공")
        except Exception as e:
            logger.error(f"Failed to publish status update event for job {job_id}: {e}")
            raise

    def update_studio_job_status(self, job_id: str, status: str, progress_detail: str = None, result_video_url: str = None):
        """
        DEPRECATED: StudioJob의 상태를 API 서버에 직접 업데이트합니다.
        대신 send_job_status_update_event를 사용하세요.
        """
        logger.warning("DEPRECATED: update_studio_job_status is called. Use send_job_status_update_event instead.")
        logger.info(f"API 호출: Job {job_id}의 상태를 {status}로 업데이트합니다.")
        try:
            url = f"{self.api_server_url}/api/v1/studio/jobs/{job_id}/status"
            payload = {
                "status": status,
                "progressDetail": progress_detail,
                "resultVideoUrl": result_video_url
            }
            # Filter out None values from payload
            payload = {k: v for k, v in payload.items() if v is not None}
            
            response = requests.patch(url, json=payload)
            response.raise_for_status()
            logger.info(f"Job {job_id}의 상태 업데이트 성공")
        except requests.exceptions.RequestException as e:
            logger.error(f"Failed to update status for job {job_id}: {e}")
            raise

# For backward compatibility during transition, old methods can be kept temporarily
# but they will be removed soon.
    def update_edit_progress(self, edit_id: str, status: str, progress_detail: str = None, final_url: str = None):
        logger.warning("DEPRECATED: update_edit_progress is called. Use update_studio_job_status instead.")
        self.update_studio_job_status(edit_id, status, progress_detail, final_url)
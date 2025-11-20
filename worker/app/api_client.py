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
RABBITMQ_EXCHANGE_NAME = os.getenv("RABBITMQ_EXCHANGE_NAME", "studio.exchange")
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
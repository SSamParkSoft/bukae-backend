import os
import uuid
import logging
from dotenv import load_dotenv
from kombu import Exchange
# 주의: celery_app의 실제 위치에 맞춰 import 경로를 조정하세요.
# 만약 celery.py가 worker 폴더에 있다면 'worker.celery'일 수 있습니다.
from app.celery import celery_app 

logger = logging.getLogger(__name__)
load_dotenv()

API_SERVER_URL = os.getenv("API_SERVER_URL")
if not API_SERVER_URL:
    raise ValueError("API_SERVER_URL 환경 변수가 설정되지 않았습니다.")

# RabbitMQ 설정
RABBITMQ_EXCHANGE_NAME = os.getenv("RABBITMQ_EXCHANGE_NAME", "bukae.exchange")
WORKER_STATUS_UPDATE_ROUTING_KEY = "worker.status.update"

# 단순 문자열 대신 객체를 사용하여, RabbitMQ에 해당 Exchange가 영구적(Durable)임을 알립니다.
status_exchange = Exchange(
    name=RABBITMQ_EXCHANGE_NAME,
    type='topic', # Spring의 Listener 패턴에 따라 topic 또는 direct 선택
    durable=True
)

class ApiClient:
    def __init__(self):
        self.api_server_url = API_SERVER_URL

    def send_job_status_update_event(self, job_id: uuid.UUID, status: str, progress_detail: str = None, result_video_url: str = None, error_message: str = None):
        """
        StudioJob의 상태를 RabbitMQ 이벤트로 발행합니다.
        """
        logger.info(f"이벤트 발행: Job {job_id} -> {status}")
        try:
            payload = {
                "jobId": str(job_id),
                "status": status,
                "progressDetail": progress_detail,
                "resultVideoUrl": result_video_url,
                "errorMessage": error_message,
            }
            # None 값 필터링
            payload = {k: v for k, v in payload.items() if v is not None}

            # Celery의 커넥션 풀을 빌려서 메시지 발행
            with celery_app.producer_pool.acquire(block=True) as producer:
                producer.publish(
                    body=payload,
                    exchange=status_exchange,
                    routing_key=WORKER_STATUS_UPDATE_ROUTING_KEY,
                    serializer='json',
                    retry=True,
                    delivery_mode=2, 
                    headers={'source': 'worker-api-client'}
                )
            logger.info(f"Job {job_id} 상태 업데이트 이벤트 발행 성공")
        except Exception as e:
            logger.error(f"Failed to publish status update event for job {job_id}: {e}")
            raise
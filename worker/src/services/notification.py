import logging
from datetime import datetime
from enum import Enum
from kombu import Exchange, Producer
from src.config import config

logger = logging.getLogger(__name__)

# [해결] ImportError의 원인이었던 JobStatus 클래스 정의
class JobStatus(Enum):
    PENDING = "PENDING"
    PROCESSING = "PROCESSING"
    SUCCESS = "SUCCESS"
    FAILED = "FAILED"

class Notifier:
    def __init__(self):
        self.ex_name = str(config.EXCHANGE_NAME)
        self.rk_name = str(config.STATUS_ROUTING_KEY)
        
        self.exchange_obj = Exchange(
            name=self.ex_name, 
            type='topic', 
            durable=True
        )

    def send_status(self, task_id: str, status: str, payload: dict = None):
        """
        RabbitMQ를 통해 작업 상태 업데이트를 전송합니다.
        """
        if payload is None: 
            payload = {}
        
        # [해결] 순환 참조 방지: 상단 임포트 대신 메서드 호출 시점에 임포트
        from src.celery_app import app
        
        message = {
            "jobId": str(task_id),
            "status": str(status),
            "timestamp": datetime.utcnow().isoformat(),
            "detail": payload
        }
        
        try:
            with app.pool.acquire(block=True) as conn:
                producer = Producer(conn)
                producer.publish(
                    message,
                    exchange=self.ex_name,
                    routing_key=self.rk_name,
                    declare=[self.exchange_obj],
                    serializer='json',
                    retry=True,
                    delivery_mode=2  # Persistent
                )
                logger.info(f"📡 [Status] {status} | Job: {task_id}")
                
        except Exception as e:
            logger.critical(f"🚨 [CRITICAL] 알림 전송 불가: {e} | Ex: {self.ex_name} | RK: {self.rk_name}")

    def progress(self, task_id: str, percent: int, msg: str):
        """진행률 업데이트 편의 메서드"""
        self.send_status(task_id, JobStatus.PROCESSING.value, {"progress": percent, "msg": msg})

    def success(self, task_id: str, payload: dict = None):
        """성공 상태 전송 편의 메서드"""
        self.send_status(task_id, JobStatus.SUCCESS.value, payload)

    def failure(self, task_id: str, error_msg: str):
        """실패 상태 전송 편의 메서드"""
        self.send_status(task_id, JobStatus.FAILED.value, {"error": error_msg})
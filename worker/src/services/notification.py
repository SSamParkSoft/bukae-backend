import json
import logging
from kombu import Exchange, Producer
from src.celery_app import app
from src.config import config

# 로거 설정 (Celery 로그 포맷을 따름)
logger = logging.getLogger(__name__)

class Notifier:
    def __init__(self):
        self.exchange = Exchange(config.EXCHANGE_NAME, type='topic', durable=True)
        self.routing_key = config.STATUS_ROUTING_KEY

    def send_status(self, task_id: str, status: str, payload: dict = None):
        """
        Spring Boot 서버로 작업 상태를 전송합니다.
        """
        if payload is None: payload = {}
        
        # 전송할 메시지 본문 구성
        message = {
            "jobId": task_id,
            "status": status,
            "progressDetail": payload,
            "resultVideoUrl": payload.get("videoUrl"),
            "errorMessage": payload.get("error")
        }
        
        # 로그에 찍을 요약 정보 (너무 긴 내용은 자름)
        log_detail = str(payload)
        if len(log_detail) > 200: 
            log_detail = log_detail[:200] + "..."

        try:
            with app.pool.acquire(block=True) as conn:
                producer = Producer(conn)
                
                # [수정] 불필요한 헤더 설정 제거 (serializer='json' 하나면 충분!)
                producer.publish(
                    message,
                    exchange=self.exchange,
                    routing_key=self.routing_key,
                    serializer='json', 
                    retry=True,
                    retry_policy={
                        "interval_start": 1,
                        "interval_step": 2,
                        "interval_max": 10,
                        "max_retries": 3
                    }
                )
                
                logger.info(f"📡 [Status -> Java] Job: {task_id} | Status: {status} | Detail: {log_detail}")
                
        except Exception as e:
            logger.error(f"⚠️ [Notification Error] 상태 전송 실패 (Job: {task_id}): {e}", exc_info=True)
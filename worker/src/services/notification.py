import json
import logging
from datetime import datetime
from kombu import Exchange, Producer
from src.celery_app import app
from src.config import config

logger = logging.getLogger(__name__)

class JobStatus:
    STARTING = "STARTING"
    PROCESSING = "PROCESSING"
    COMPLETED = "COMPLETED"
    FAILED = "FAILED"

class Notifier:
    """
    [현업 실무급 Notifier]
    - Java 서버와 규격화된 메시지 통신
    - RabbitMQ 연결 안정성 확보
    """
    
    def __init__(self):
        # EXCHANGE_NAME이 None일 경우를 대비해 기본값 studio.exchange 사용
        self.exchange_name = str(config.EXCHANGE_NAME or "studio.exchange")
        self.exchange = Exchange(
            name=self.exchange_name, 
            type='topic', 
            durable=True
        )

    def _create_envelope(self, task_id: str, status: str, payload: dict) -> dict:
        """메시지 표준 포맷(Envelope) 생성"""
        return {
            "header": {
                "version": "1.0",
                "timestamp": datetime.utcnow().isoformat() + "Z",
                "source": "worker-video-engine"
            },
            "body": {
                "jobId": str(task_id),
                "status": status,
                "detail": payload,
                "resultVideoUrl": payload.get("videoUrl") if payload else None,
                "errorMessage": payload.get("error") if payload else None
            }
        }

    def send_status(self, task_id: str, status: str, payload: dict = None):
        """
        RabbitMQ 브로커를 통해 Spring Boot 서버로 상태 전송
        """
        if payload is None: 
            payload = {}
        
        message = self._create_envelope(task_id, status, payload)
        
        # [중요] Byte 에러 방지: routing_key와 exchange 명칭이 반드시 문자열임을 보장
        target_routing_key = str(config.STATUS_ROUTING_KEY or "studio.status.update")
        
        try:
            # 커넥션 풀을 통해 안정적으로 RabbitMQ 접근
            with app.pool.acquire(block=True) as conn:
                producer = Producer(conn)
                
                producer.publish(
                    message,
                    exchange=self.exchange_name, # 객체가 아닌 문자열 이름 전달
                    routing_key=target_routing_key,
                    declare=[self.exchange],
                    serializer='json',
                    content_type='application/json',
                    retry=True,
                    retry_policy={
                        "interval_start": 0.5,
                        "interval_step": 1,
                        "interval_max": 5,
                        "max_retries": 5
                    },
                    delivery_mode=2 # 메시지 영속성 보장
                )
                
                logger.info(f"📡 [Status] {status} | Job: {task_id}")
                
        except Exception as e:
            # 알림 실패가 전체 작업을 중단시키지 않도록 로깅만 수행
            logger.critical(
                f"🚨 [CRITICAL] 알림 전송 불가 (Job: {task_id}, Status: {status}): {e}", 
                exc_info=True
            )

    def progress(self, task_id: str, percent: int, msg: str):
        """진행률 업데이트용 편의 메서드"""
        self.send_status(task_id, JobStatus.PROCESSING, {
            "progress": percent,
            "msg": msg
        })
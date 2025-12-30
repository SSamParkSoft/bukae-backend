import logging
from datetime import datetime
from enum import Enum
from kombu import Exchange, Producer
from src.config import config

logger = logging.getLogger(__name__)

class JobStatus(Enum):
    PENDING = "PENDING"
    PROCESSING = "PROCESSING"
    COMPLETED = "COMPLETED"
    FAILED = "FAILED"

class Notifier:
    """
    [Java Spring Boot 호환성 특화 서비스]
    Python의 dict 구조를 Java의 WorkerJobStatusUpdate DTO로 변환하여 전송합니다.
    """
    def __init__(self):
        self.ex_name = config.EXCHANGE_NAME
        self.rk_name = config.STATUS_ROUTING_KEY
        # Java TopicExchange와 호환되도록 설정
        self.exchange_obj = Exchange(name=self.ex_name, type='topic', durable=True)

    def execute_send(self, payload: dict):
        """
        worker-light에 의해 호출되는 실제 RabbitMQ 메시지 발행 메서드.
        """
        from src.celery_app import app
        
        # 1. Java DTO 규격에 맞춘 데이터 정규화
        # Java 측 progressDetail은 Map<String, Object> 형태임
        progress_detail = {
            "message": payload.get("msg", ""),
            "percent": payload.get("progress", 0)
        }

        # 2. 최종 메시지 구성 (CamelCase 필드명 준수)
        message = {
            "jobId": str(payload.get("jobId")),
            "status": str(payload.get("status")),
            "progressDetail": progress_detail,
            "resultVideoUrl": payload.get("videoUrl"),
            "errorMessage": payload.get("error"),
            "timestamp": datetime.utcnow().isoformat()
        }
        
        # 3. RabbitMQ 전송 (커넥션 풀 활용)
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
                    delivery_mode=2  # Persistent (메시지 보존)
                )
                logger.info(f"📡 [MQ-PUSH] {payload.get('status')} | Job: {payload.get('jobId')}")
        except Exception as e:
            logger.error(f"🚨 [MQ-NOTIFY-ERROR] 전송 실패: {e}")
            raise e
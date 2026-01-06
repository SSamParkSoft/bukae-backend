import logging
from datetime import datetime, timezone
from enum import Enum
from kombu import Exchange, Producer
from src.config import config
from src.logger import get_logger

# [Production-Grade Logging] 구조화된 로거 사용
logger = get_logger(__name__)

class JobStatus(Enum):
    PENDING = "PENDING"
    PROCESSING = "PROCESSING"
    COMPLETED = "COMPLETED"
    FAILED = "FAILED"

class Notifier:
    """
    [Java Spring Boot Compatibility Layer]
    Python Worker의 내부 상태를 Java Backend가 이해할 수 있는 규격(DTO)으로 변환하여 전송합니다.
    
    * 역할:
    1. Bridge: Python Recrod(Dict) -> Java POJO(JSON) 매핑 담당.
    2. Naming Convention: snake_case -> camelCase 자동 변환 (수작업 매핑을 통해 명시성 확보).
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
        # Java의 WorkerJobStatusUpdate.java 클래스와 필드명이 정확히 일치해야 합니다.
        message = {
            "jobId": str(payload.get("jobId")),
            "status": str(payload.get("status")),
            "progressDetail": progress_detail, # 중첩 객체 구조 유지
            "resultVideoUrl": payload.get("videoUrl"),
            "errorMessage": payload.get("error"),
            # [Fix] deprecated utcnow -> timezone-aware datetime
            "timestamp": datetime.now(timezone.utc).isoformat()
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
                logger.debug(f"📡 [MQ-PUSH] {payload.get('status')} | Job: {payload.get('jobId')}")
        except Exception as e:
            logger.error(f"🚨 [MQ-NOTIFY-ERROR] 전송 실패: {e}")
            raise e
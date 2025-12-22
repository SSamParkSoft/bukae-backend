import json
import logging
import time
from datetime import datetime
from kombu import Exchange, Producer
from src.celery_app import app
from src.config import config

logger = logging.getLogger(__name__)

# [고도화] 상태값 상수화 (Typo 방지 및 유지보수성 향상)
class JobStatus:
    STARTING = "STARTING"
    PROCESSING = "PROCESSING"
    COMPLETED = "COMPLETED"
    FAILED = "FAILED"

class Notifier:
    """
    [현업 실무급 Notifier]
    - Envelope Pattern: 모든 메시지에 타임스탬프와 메타데이터 포함
    - Connection Resilience: Kombu 커넥션 풀을 통한 효율적 자원 관리
    - Structured Logging: 로그 분석기(ELK 등)에서 읽기 좋은 포맷 사용
    """
    
    def __init__(self):
        # Exchange 설정을 클래스 변수 수준으로 관리하여 재사용
        self.exchange = Exchange(
            name=config.EXCHANGE_NAME, 
            type='topic', 
            durable=True
        )
        self.routing_key = config.STATUS_ROUTING_KEY

    def _create_envelope(self, task_id: str, status: str, payload: dict) -> dict:
        """메시지 표준 규격(Envelope) 생성"""
        return {
            "header": {
                "version": "1.0",
                "timestamp": datetime.utcnow().isoformat() + "Z", # ISO 8601 UTC
                "source": "worker-video-engine"
            },
            "body": {
                "jobId": task_id,
                "status": status,
                "detail": payload,
                # 하위 호환성 및 편의를 위한 필드 추출
                "resultVideoUrl": payload.get("videoUrl") if payload else None,
                "errorMessage": payload.get("error") if payload else None
            }
        }

    def send_status(self, task_id: str, status: str, payload: dict = None):
        """
        Spring Boot 서버로 작업 상태를 전송 (Retry 로직 포함)
        """
        if payload is None: 
            payload = {}
        
        # 1. 규격화된 메시지 생성
        message = self._create_envelope(task_id, status, payload)
        
        # 2. 로깅 최적화
        log_msg = f"📡 [Status Update] {status} | Job: {task_id}"
        if status == JobStatus.FAILED:
            logger.error(f"{log_msg} | Error: {payload.get('error')}")
        else:
            logger.info(log_msg)

        try:
            # 3. Connection Pool에서 안전하게 커넥션 획득
            with app.pool.acquire(block=True) as conn:
                producer = Producer(conn)
                
                # 4. 발행 (전송 보장 설정 적용)
                producer.publish(
                    message,
                    exchange=self.exchange,
                    routing_key=self.routing_key,
                    declare=[self.exchange], # Exchange가 없을 경우 자동 생성
                    serializer='json',
                    content_type='application/json',
                    retry=True,
                    retry_policy={
                        "interval_start": 0.5,  # 첫 재시도 간격
                        "interval_step": 1,     # 재시도마다 늘어날 간격
                        "interval_max": 5,      # 최대 간격
                        "max_retries": 5        # 최대 5회 시도
                    },
                    delivery_mode=2  # Persistent (메시지 영속성 보장)
                )
                
        except Exception as e:
            # 상태 전송 실패는 비즈니스 로직을 중단시켜선 안 되지만, 반드시 기록되어야 함
            logger.critical(
                f"🚨 [CRITICAL] 상태 전송 불가 (Job: {task_id}, Status: {status}): {e}", 
                exc_info=True
            )

    def progress(self, task_id: str, percent: int, msg: str):
        """진행률 전송 전용 헬퍼 메소드"""
        self.send_status(task_id, JobStatus.PROCESSING, {
            "progress": percent,
            "msg": msg
        })
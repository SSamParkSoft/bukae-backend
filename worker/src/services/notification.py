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
            # Connection Pool에서 연결 빌려오기
            with app.pool.acquire(block=True) as conn:
                producer = Producer(conn)
                
                # 메시지 발행
                producer.publish(
                    message,
                    exchange=self.exchange,
                    routing_key=self.routing_key,
                    serializer='json',              # [핵심] JSON 자동 직렬화
                    content_type='application/json', # [권장] 명시적 타입 지정
                    content_encoding='utf-8',
                    retry=True
                )
                
                # [개선] 로그를 INFO 레벨로, 더 자세하게 출력
                logger.info(f"📡 [Status -> Java] Job: {task_id} | Status: {status} | Detail: {log_detail}")
                
        except Exception as e:
            # [개선] 에러 발생 시 ERROR 레벨로 출력
            logger.error(f"⚠️ [Notification Error] 상태 전송 실패 (Job: {task_id}): {e}", exc_info=True)
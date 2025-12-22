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
    def __init__(self):
        # 1. 환경변수 로드 및 기본값 강제 적용 (None 방지)
        ex_name = str(config.EXCHANGE_NAME or "studio.exchange")
        rt_key = str(config.STATUS_ROUTING_KEY or "studio.status.update")
        
        # 2. Exchange 객체 생성
        self.exchange = Exchange(
            name=ex_name, 
            type='topic', 
            durable=True
        )
        self.routing_key = rt_key
        logger.debug(f"✅ Notifier 초기화됨: Exchange={ex_name}, RoutingKey={rt_key}")

    def _create_envelope(self, task_id: str, status: str, payload: dict) -> dict:
        return {
            "header": {
                "version": "1.0",
                "timestamp": datetime.utcnow().isoformat() + "Z",
                "source": "worker-video-engine"
            },
            "body": {
                "jobId": str(task_id or "unknown"),
                "status": str(status or "UNKNOWN"),
                "detail": payload or {},
                "resultVideoUrl": payload.get("videoUrl") if payload else None,
                "errorMessage": payload.get("error") if payload else None
            }
        }

    def send_status(self, task_id: str, status: str, payload: dict = None):
        if payload is None: payload = {}
        message = self._create_envelope(task_id, status, payload)
        
        try:
            with app.pool.acquire(block=True) as conn:
                # [실무 포인트] exchange에는 문자열 이름이 아닌 Exchange 객체 자체를 넘기는 것이 가장 안전합니다.
                producer = Producer(conn)
                
                # 3. 모든 파라미터가 bytes로 변환 가능한지 최종 확인
                producer.publish(
                    message,
                    exchange=self.exchange,  # 객체 전달
                    routing_key=str(self.routing_key), # 명시적 형변환
                    declare=[self.exchange],
                    serializer='json',
                    content_type='application/json',
                    retry=True,
                    retry_policy={
                        "interval_start": 0.5,
                        "interval_step": 1,
                        "interval_max": 5,
                        "max_retries": 3
                    },
                    delivery_mode=2
                )
                logger.info(f"📡 [Status Update] {status} | Job: {task_id}")
                
        except Exception as e:
            # 여기서 에러가 나면 환경변수가 비어있는지 반드시 확인해야 합니다.
            logger.critical(f"🚨 [CRITICAL] 알림 전송 불가: {e} | Ex: {self.exchange.name} | RK: {self.routing_key}")

    def progress(self, task_id: str, percent: int, msg: str):
        self.send_status(task_id, JobStatus.PROCESSING, {
            "progress": percent,
            "msg": str(msg or "")
        })
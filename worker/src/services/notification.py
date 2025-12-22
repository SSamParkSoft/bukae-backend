import logging
from datetime import datetime
from enum import Enum
from kombu import Exchange, Producer
from src.config import config

logger = logging.getLogger(__name__)

class JobStatus(Enum):
    PENDING = "PENDING"
    PROCESSING = "PROCESSING"
    COMPLETED = "COMPLETED" # Java StudioJobStatus와 매칭
    FAILED = "FAILED"

class Notifier:
    def __init__(self):
        self.ex_name = str(config.EXCHANGE_NAME)
        self.rk_name = str(config.STATUS_ROUTING_KEY)
        self.exchange_obj = Exchange(name=self.ex_name, type='topic', durable=True)

    def send_status(self, task_id: str, status: str, payload: dict = None):
        """
        [핵심 수정] Java DTO의 Map<String, Object> progressDetail 규격 준수
        """
        if payload is None: payload = {}
        from src.celery_app import app
        
        # 1. progressDetail을 Map 형태로 구성
        # 자바에서 Map으로 선언되어 있으므로 반드시 딕셔너리 형태여야 함
        prog_detail = {
            "message": payload.get("msg", ""),
            "percent": payload.get("progress", 0)
        }

        # 2. 자바 DTO 필드명과 1:1 매칭
        message = {
            "jobId": str(task_id),
            "status": str(status),
            "progressDetail": prog_detail,           # 👈 핵심: 문자열이 아닌 Dict 전달
            "resultVideoUrl": payload.get("videoUrl"),
            "errorMessage": payload.get("error"),
            "timestamp": datetime.utcnow().isoformat()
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
                    delivery_mode=2
                )
                logger.info(f"📡 [MQ-PUSH] {status} | Job: {task_id}")
        except Exception as e:
            logger.error(f"🚨 [MQ-NOTIFY-ERROR] {e} | Job: {task_id}")

    def progress(self, task_id: str, percent: int, msg: str):
        self.send_status(task_id, JobStatus.PROCESSING.value, {
            "progress": percent, 
            "msg": msg
        })

    def success(self, task_id: str, video_url: str):
        self.send_status(task_id, JobStatus.COMPLETED.value, {
            "videoUrl": video_url,
            "msg": "렌더링 완료"
        })

    def failure(self, task_id: str, error_msg: str):
        self.send_status(task_id, JobStatus.FAILED.value, {
            "error": error_msg,
            "msg": "작업 실패"
        })
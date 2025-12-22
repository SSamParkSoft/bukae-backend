import logging
from datetime import datetime
from kombu import Exchange, Producer
from src.celery_app import app
from src.config import config

logger = logging.getLogger(__name__)

class Notifier:
    def __init__(self):
        # 초기화 시점에 값을 고정하고 로그로 한 번 더 확인
        self.ex_name = str(config.EXCHANGE_NAME)
        self.rk_name = str(config.STATUS_ROUTING_KEY)
        
        self.exchange_obj = Exchange(
            name=self.ex_name, 
            type='topic', 
            durable=True
        )

    def send_status(self, task_id: str, status: str, payload: dict = None):
        if payload is None: payload = {}
        
        # 메시지 규격화
        message = {
            "jobId": str(task_id),
            "status": str(status),
            "timestamp": datetime.utcnow().isoformat(),
            "detail": payload
        }
        
        try:
            with app.pool.acquire(block=True) as conn:
                producer = Producer(conn)
                # exchange에 객체가 아닌 '문자열 이름'을 직접 전달하는 것이 가장 에러가 적습니다.
                producer.publish(
                    message,
                    exchange=self.ex_name,
                    routing_key=self.rk_name,
                    declare=[self.exchange_obj],
                    serializer='json',
                    retry=True,
                    delivery_mode=2
                )
                logger.info(f"📡 [Status] {status} | Job: {task_id}")
                
        except Exception as e:
            # 알림 에러가 메인 비즈니스 로직(렌더링)을 방해하지 않도록 처리
            logger.critical(f"🚨 [CRITICAL] 알림 전송 불가: {e} | Ex: {self.ex_name} | RK: {self.rk_name}")

    def progress(self, task_id: str, percent: int, msg: str):
        self.send_status(task_id, "PROCESSING", {"progress": percent, "msg": msg})
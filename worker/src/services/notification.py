import json # 추가
from kombu import Exchange, Producer, Connection
from src.celery_app import app
from src.config import config

class Notifier:
    def __init__(self):
        self.exchange = Exchange(config.EXCHANGE_NAME, type='topic', durable=True)
        self.routing_key = config.STATUS_ROUTING_KEY

    def send_status(self, task_id: str, status: str, payload: dict = None):
        if payload is None: payload = {}
        
        message = {
            "jobId": task_id,
            "status": status,
            "progressDetail": payload,
            "resultVideoUrl": payload.get("videoUrl"),
            "errorMessage": payload.get("error")
        }
        
        try:
            with app.pool.acquire(block=True) as conn:
                producer = Producer(conn)
                # [수정] json.dumps로 직렬화하여 전송 (Kombu 버전에 따라 자동 직렬화가 안 될 수 있음)
                # 하지만 content_type='application/json'을 주면 Kombu가 알아서 해줄 수도 있지만
                # 가장 확실한 건 본문을 json string으로 보내는 것입니다.
                # 여기서는 serializer='json' 옵션을 사용하여 Kombu에게 맡깁니다.
                producer.publish(
                    message,
                    exchange=self.exchange,
                    routing_key=self.routing_key,
                    serializer='json', # [핵심] JSON 직렬화 명시
                    retry=True
                )
                print(f"📡 [Status -> Java] {task_id}: {status}")
        except Exception as e:
            print(f"⚠️ Failed to send notification: {e}")
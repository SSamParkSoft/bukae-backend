import json
from kombu import Exchange, Producer
from src.celery_app import app
from src.config import config

class Notifier:
    def __init__(self):
        self.exchange = Exchange(config.EXCHANGE_NAME, type='topic', durable=True)

    def send_status(self, task_id: str, status: str, payload: dict = None):
        if payload is None:
            payload = {}

        message = {
            "taskId": task_id,
            "status": status,
            "data": payload
        }

        # Connection Pool을 사용하여 스레드 안전하게 발행
        with app.pool.acquire(block=True) as conn:
            producer = Producer(conn)
            producer.publish(
                message,
                exchange=self.exchange,
                routing_key=config.STATUS_ROUTING_KEY,
                content_type='application/json',
                retry=True
            )
            print(f"📡 [Notification] {task_id} -> {status}")
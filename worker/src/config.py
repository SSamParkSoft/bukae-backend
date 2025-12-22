import os
from dataclasses import dataclass

@dataclass(frozen=True)
class Config:
    def _clean(self, key: str, default: str) -> str:
        """환경변수 값에서 따옴표와 공백을 제거하는 안전장치"""
        val = os.getenv(key)
        if not val:
            return default
        # 양끝 공백 제거 및 따옴표(" , ') 제거
        return str(val).strip().strip('"').strip("'")

    def __init__(self):
        # 1. RabbitMQ / Celery (세척 로직 적용)
        self.BROKER_URL = self._clean('AMQP_URL', 'amqp://guest:guest@localhost:5672/')
        self.EXCHANGE_NAME = self._clean('RABBITMQ_EXCHANGE_NAME', 'studio.exchange')
        self.WORK_QUEUE_NAME = self._clean('RABBITMQ_WORK_QUEUE_NAME', 'studio.work.queue')
        self.WORK_ROUTING_KEY = self._clean('RABBITMQ_WORK_ROUTING_KEY', 'studio.work.create')
        self.STATUS_ROUTING_KEY = self._clean('RABBITMQ_STATUS_ROUTING_KEY', 'studio.status.update')

        # 2. AI / Supabase
        self.GOOGLE_API_KEY = os.getenv('GOOGLE_API_KEY', '')
        self.SUPABASE_URL = os.getenv('SUPABASE_URL', '')
        self.SUPABASE_KEY = os.getenv('SUPABASE_KEY', '')
        self.SUPABASE_BUCKET_NAME = os.getenv('SUPABASE_BUCKET_NAME', 'bukae-files')

        # 3. Tuning
        self.WORKER_CONCURRENCY = int(os.getenv('WORKER_CONCURRENCY', '1'))
        self.DEFAULT_FONT_PATH = os.getenv('DEFAULT_FONT_PATH', '/usr/share/fonts/truetype/custom')

config = Config()
import os
from dataclasses import dataclass

@dataclass(frozen=True)
class Config:
    # RabbitMQ / Celery
    BROKER_URL: str = os.getenv('CELERY_BROKER_URL') or os.getenv('AMQP_URL', 'amqp://guest:guest@localhost:5672/')
    EXCHANGE_NAME: str = os.getenv('RABBITMQ_EXCHANGE_NAME', 'studio.exchange')
    WORK_QUEUE_NAME: str = os.getenv('RABBITMQ_WORK_QUEUE_NAME', 'studio.work.queue')
    WORK_ROUTING_KEY: str = os.getenv('RABBITMQ_WORK_ROUTING_KEY', 'studio.work.create')
    STATUS_ROUTING_KEY: str = os.getenv('RABBITMQ_STATUS_ROUTING_KEY', 'studio.status.update')

    # AI / Google
    GOOGLE_API_KEY: str = os.getenv('GOOGLE_API_KEY', '')

    # Supabase
    SUPABASE_URL: str = os.getenv('SUPABASE_URL', '')
    SUPABASE_KEY: str = os.getenv('SUPABASE_KEY', '')
    SUPABASE_BUCKET_NAME: str = os.getenv('SUPABASE_BUCKET_NAME', 'bukae-files')

    # Worker Tuning
    WORKER_CONCURRENCY: int = int(os.getenv('WORKER_CONCURRENCY', '1'))
    TEMP_DIR: str = os.getenv('TEMP_DIR', '/workspace/temp')
    DEFAULT_FONT_PATH: str = os.getenv('DEFAULT_FONT_PATH', '/usr/share/fonts/truetype/custom')

config = Config()
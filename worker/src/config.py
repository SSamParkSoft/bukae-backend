import os
from dataclasses import dataclass

@dataclass(frozen=True)
class Config:
    # --- RabbitMQ Connection ---
    # 예: amqp://guest:guest@localhost:5672//
    BROKER_URL: str = os.getenv('AMQP_URL', 'amqp://guest:guest@rabbitmq:5672/')

    # --- Exchange (Java: rabbitmq.exchange.name) ---
    EXCHANGE_NAME: str = os.getenv('RABBITMQ_EXCHANGE_NAME', 'studio.exchange')

    # --- Work Queue (Java -> Python) ---
    WORK_QUEUE_NAME: str = os.getenv('RABBITMQ_WORK_QUEUE_NAME', 'studio.work.queue')
    WORK_ROUTING_KEY: str = os.getenv('RABBITMQ_WORK_ROUTING_KEY', 'studio.work.create')

    # --- Status Queue (Python -> Java) ---
    STATUS_QUEUE_NAME: str = os.getenv('RABBITMQ_STATUS_QUEUE_NAME', 'studio.status.queue')
    STATUS_ROUTING_KEY: str = os.getenv('RABBITMQ_STATUS_ROUTING_KEY', 'studio.status.update')

    # --- Storage & Paths ---
    SUPABASE_URL: str = os.getenv('SUPABASE_URL', '')
    SUPABASE_KEY: str = os.getenv('SUPABASE_SERVICE_ROLE_KEY', '')
    SUPABASE_BUCKET_NAME: str = os.getenv('SUPABASE_BUCKET_NAME', 'bukae-files')
    
    TEMP_DIR: str = "/workspace/temp"
    DEFAULT_FONT_PATH: str = "/workspace/fonts/NanumGothicBold.ttf"

config = Config()
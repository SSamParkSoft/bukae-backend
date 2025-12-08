import os
from dataclasses import dataclass

@dataclass(frozen=True)
class Config:
    # RabbitMQ
    BROKER_URL: str = os.getenv('AMQP_URL', 'amqp://guest:guest@rabbitmq:5672/')
    SPRING_IN_QUEUE: str = os.getenv('SPRING_IN_QUEUE', 'studio.work.queue')
    EXCHANGE_NAME: str = os.getenv('RABBITMQ_EXCHANGE_NAME', 'studio.exchange')
    STATUS_ROUTING_KEY: str = os.getenv('WORKER_STATUS_UPDATE_ROUTING_KEY', 'studio.status.update')
    
    # Storage
    AWS_ACCESS_KEY: str = os.getenv('AWS_ACCESS_KEY_ID')
    AWS_SECRET_KEY: str = os.getenv('AWS_SECRET_ACCESS_KEY')
    AWS_BUCKET_NAME: str = os.getenv('AWS_BUCKET_NAME', 'bukae-bucket')
    AWS_REGION: str = os.getenv('AWS_REGION', 'ap-northeast-2')
    
    # Local Paths
    TEMP_DIR: str = "/workspace/temp"  # Docker Volume
    FONT_PATH: str = os.getenv('DEFAULT_FONT_PATH', '/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf')

config = Config()
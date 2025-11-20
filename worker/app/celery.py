import os
from celery import Celery
from dotenv import load_dotenv

# .env 파일에서 환경 변수 로드
load_dotenv()

# Firebase 초기화 (Celery 워커 시작 시 1회 수행)
from app.clients.storage_client import initialize_firebase
initialize_firebase()

# RabbitMQ Broker URL
amqp_url = os.getenv('AMQP_URL')
if not amqp_url:
    raise ValueError("AMQP_URL 환경 변수가 설정되지 않았습니다.")

# PostgreSQL Result Backend URL 구성
db_user = os.getenv('POSTGRES_USER')
db_password = os.getenv('POSTGRES_PASSWORD')
db_name = os.getenv('POSTGRES_DB')
db_host = "db"  # docker-compose 서비스 이름
db_port = "5432"
result_backend_url = f"db+postgresql://{db_user}:{db_password}@{db_host}:{db_port}/{db_name}"


# Celery 앱 생성
celery_app = Celery(
    'app',
    broker=amqp_url,
    backend=result_backend_url,
    include=[
        'app.tasks.pipeline_task',
        'app.tasks.media_tasks',
        'app.tasks.ai_tasks'
    ]
)

# Celery 설정을 업데이트할 수 있습니다。
celery_app.conf.update(
    task_serializer='json',
    accept_content=['json'],
    result_serializer='json',
    timezone='Asia/Seoul',
    enable_utc=False,
    broker_connection_retry_on_startup=True,
    # QoS 설정을 명시적으로 추가하여 global_qos 경고를 해결합니다.
    broker_transport_options={
        'qos': {'prefetch_count': 1, 'global_qos': False}
    }
)

from kombu import Queue

# 1. 역할별 큐 정의
celery_app.conf.task_queues = (
    Queue('pipeline', routing_key='pipeline.#'),
    Queue('media_tasks', routing_key='media.#'),
    Queue('ai_tasks', routing_key='ai.#'),
)

# 2. 태스크의 경로에 따라 어떤 큐로 보낼지 결정
celery_app.conf.task_routes = {
    'app.tasks.pipeline_task.*': {'queue': 'pipeline'},
    'app.tasks.media_tasks.*': {'queue': 'media_tasks'},
    'app.tasks.ai_tasks.*': {'queue': 'ai_tasks'},
}

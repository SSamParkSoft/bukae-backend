import os
from celery import Celery
from dotenv import load_dotenv
from kombu import Queue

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
    
    # -------------------------------------------------------
    # RabbitMQ 4.0 대응: Prefetch 설정
    # global_qos=False를 명시적으로 설정하여 경고를 방지합니다.
    # -------------------------------------------------------
    worker_prefetch_multiplier=1, # 워커가 한 번에 1개만 가져감 (Pika의 prefetch_count=1과 동일)
    task_acks_late=True,          # 작업 완료 후 Ack (안전성)
    broker_transport_options={
        'global_qos': False,      # RabbitMQ 4.0 호환 (채널 단위가 아닌 소비자 단위 QoS)
    }
)

# 1. 역할별 큐 정의
celery_app.conf.task_queues = (
    Queue('pipeline', routing_key='pipeline.#', queue_arguments={'x-queue-type': 'quorum'}),
    Queue('media_tasks', routing_key='media.#', queue_arguments={'x-queue-type': 'quorum'}),
    Queue('ai_tasks', routing_key='ai.#', queue_arguments={'x-queue-type': 'quorum'}),
)

# 태스크 라우팅
celery_app.conf.task_routes = {
    'app.tasks.pipeline_task.*': {'queue': 'pipeline'},
    'app.tasks.media_tasks.*': {'queue': 'media_tasks'},
    'app.tasks.ai_tasks.*': {'queue': 'ai_tasks'},
}

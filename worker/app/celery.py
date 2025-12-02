import os
from celery import Celery
from dotenv import load_dotenv
from kombu import Queue

# .env 파일에서 환경 변수 로드
load_dotenv()

from app.clients.storage_client import initialize_firebase
initialize_firebase()

# RabbitMQ Broker URL
amqp_url = os.getenv('AMQP_URL')
if not amqp_url:
    raise ValueError("AMQP_URL 환경 변수가 설정되지 않았습니다.")

# Celery 앱 생성
celery_app = Celery(
    'app',
    broker=amqp_url,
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
    task_ignore_result=True,
    worker_prefetch_multiplier=1,
    task_acks_late=True,
    broker_transport_options={
        'global_qos': False,
    }
)

# DLX 설정 (Consumer와 동일한 Exchange 사용)
dlx_args = {
    'x-queue-type': 'quorum',
    'x-dead-letter-exchange': 'bukae.dlx',
    'x-dead-letter-routing-key': 'dead.tasks'
}

# 1. 역할별 큐 정의 (DLX 설정 추가됨)
celery_app.conf.task_queues = (
    Queue('pipeline', routing_key='pipeline.#', queue_arguments=dlx_args),
    Queue('media_tasks', routing_key='media.#', queue_arguments=dlx_args),
    Queue('ai_tasks', routing_key='ai.#', queue_arguments=dlx_args),
)

# 태스크 라우팅
celery_app.conf.task_routes = {
    'app.tasks.pipeline_task.*': {'queue': 'pipeline'},
    'app.tasks.media_tasks.*': {'queue': 'media_tasks'},
    'app.tasks.ai_tasks.*': {'queue': 'ai_tasks'},
}
from celery import Celery
from kombu import Queue, Exchange
from src.config import config

# ---------------------------------------------------------------------------
# 1. Celery App
# ---------------------------------------------------------------------------

app = Celery(
    'bukae_worker',
    broker=config.BROKER_URL,
    include=['src.tasks']
)

# ---------------------------------------------------------------------------
# 2. Exchange (Spring과 동일)
# ---------------------------------------------------------------------------

studio_exchange = Exchange(
    name=config.EXCHANGE_NAME,
    type='topic',
    durable=True
)

# ---------------------------------------------------------------------------
# 3. Queue (Classic + Lazy)
# ---------------------------------------------------------------------------

work_queue_args = {
    "x-queue-mode": "lazy",
    "x-dead-letter-exchange": "studio.dlx",
    "x-dead-letter-routing-key": f"{config.WORK_QUEUE_NAME}.dlq"
}

# ---------------------------------------------------------------------------
# 4. Celery Config
# ---------------------------------------------------------------------------

app.conf.update(
    # ---- Serialization (Java <-> Python) ----
    task_serializer='json',
    accept_content=['json'],
    result_serializer='json',

    # ---- Timezone ----
    timezone='Asia/Seoul',
    enable_utc=True,

    # ---- Queue ----
    task_queues=[
        Queue(
            name=config.WORK_QUEUE_NAME,
            exchange=studio_exchange,
            routing_key=config.WORK_ROUTING_KEY,
            queue_arguments=work_queue_args
        )
    ],

    # ---- Routing ----
    task_routes={
        'tasks.process_video': {
            'queue': config.WORK_QUEUE_NAME,
            'exchange': config.EXCHANGE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        }
    },

    # ---- Worker Tuning (ffmpeg 최적화) ----
    worker_concurrency=1,              # t3.small 기준
    worker_prefetch_multiplier=1,      # 한 번에 하나만
    task_acks_late=True,               # 작업 끝나야 ack
    task_reject_on_worker_lost=True,   # 워커 죽으면 재큐
)

if __name__ == "__main__":
    app.start()

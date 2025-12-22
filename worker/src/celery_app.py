from celery import Celery
from kombu import Queue, Exchange
from src.config import config

# ---------------------------------------------------------------------------
# 1. Celery App 초기화
# ---------------------------------------------------------------------------
app = Celery(
    'bukae_worker',
    broker=config.BROKER_URL,
    include=['src.tasks']
)

# ---------------------------------------------------------------------------
# 2. Exchange & Queue 설정 (Spring Boot와 100% 일치)
# ---------------------------------------------------------------------------
studio_exchange = Exchange(
    name=config.EXCHANGE_NAME,
    type='topic',
    durable=True
)

# [고도화] DLX 설정 상수화 및 동적 매핑
DLX_EXCHANGE_NAME = "studio.dlx"
work_queue_args = {
    "x-queue-mode": "lazy",  # 디스크 기반 큐 (메모리 절약)
    "x-dead-letter-exchange": DLX_EXCHANGE_NAME,
    "x-dead-letter-routing-key": f"{config.WORK_QUEUE_NAME}.dlq"
}

# ---------------------------------------------------------------------------
# 3. 실무급 상세 설정 (Worker Tuning)
# ---------------------------------------------------------------------------
app.conf.update(
    # ---- 브로커 연결 안정성 ----
    broker_connection_retry_on_startup=True, # 시작 시 연결 실패하면 재시도
    broker_transport_options={
        'max_retries': 5,
        'interval_start': 0.5,
        'interval_step': 1,
        'interval_max': 5,
    },

    # ---- 데이터 규격 (Java 호환성) ----
    task_serializer='json',
    accept_content=['json'],
    result_serializer='json',

    # ---- 시간 설정 ----
    timezone='Asia/Seoul',
    enable_utc=True,

    # ---- 큐 정의 ----
    task_queues=[
        Queue(
            name=config.WORK_QUEUE_NAME,
            exchange=studio_exchange,
            routing_key=config.WORK_ROUTING_KEY,
            queue_arguments=work_queue_args
        )
    ],

    # ---- 라우팅 정의 ----
    task_routes={
        'tasks.process_video': {
            'queue': config.WORK_QUEUE_NAME,
            'exchange': config.EXCHANGE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        }
    },

    # ---- 워커 성능 최적화 (FFmpeg 작업 특화) ----
    # FFmpeg는 CPU를 많이 쓰므로 동시 작업 수를 제한하는 것이 정석입니다.
    worker_concurrency=config.WORKER_CONCURRENCY,
    worker_prefetch_multiplier=1,      # 긴 작업이므로 미리 가져오지 않음
    task_acks_late=True,               # 작업 완료 후 ack (유실 방지)
    task_reject_on_worker_lost=True,   # 프로세스 다운 시 작업 자동 복구
    
    # ---- 기타 보안 및 안정성 ----
    worker_max_tasks_per_child=50,     # 메모리 누수 방지를 위해 주기적으로 프로세스 재시작
    task_time_limit=600,               # 한 작업당 최대 10분 제한 (무한 루프 방지)
)

if __name__ == "__main__":
    app.start()
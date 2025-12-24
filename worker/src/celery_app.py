from celery import Celery
from kombu import Queue, Exchange
from src.config import config

# ---------------------------------------------------------------------------
# 1. Celery App 인스턴스화
# ---------------------------------------------------------------------------
app = Celery(
    'bukae_worker',
    broker=config.BROKER_URL,
    include=['src.tasks']
)

# ---------------------------------------------------------------------------
# 2. 메시지 라우팅 설정 (RabbitMQ 구조체 정의)
# ---------------------------------------------------------------------------
# Spring Boot와 공유하는 메인 Exchange
studio_exchange = Exchange(
    name=config.EXCHANGE_NAME,
    type='topic',
    durable=True
)

# Dead Letter Exchange (실패한 작업 관리용)
DLX_EXCHANGE_NAME = "studio.dlx"

# ---------------------------------------------------------------------------
# 3. 상세 구성 (Performance & Reliability Tuning)
# ---------------------------------------------------------------------------
app.conf.update(
    # [네트워크] 브로커 연결 실패 시 초기 기동 허용 및 재시도 전략
    broker_connection_retry_on_startup=True,
    broker_transport_options={
        'max_retries': 5,
        'interval_start': 0.5,
        'interval_step': 1,
        'interval_max': 5,
    },

    # [직렬화] Java <-> Python 호환성을 위한 JSON 규격 강제
    task_serializer='json',
    accept_content=['json'],
    result_serializer='json',

    # [시간대]
    timezone='Asia/Seoul',
    enable_utc=True,

    # [큐 정의] DLX 및 Lazy Mode 적용
    task_queues=[
        Queue(
            name=config.WORK_QUEUE_NAME,
            exchange=studio_exchange,
            routing_key=config.WORK_ROUTING_KEY,
            queue_arguments={
                "x-queue-mode": "lazy",               # 메모리 효율 극대화
                "x-dead-letter-exchange": DLX_EXCHANGE_NAME,
                "x-dead-letter-routing-key": f"{config.WORK_QUEUE_NAME}.dlq"
            }
        )
    ],

    # [라우팅] 특정 태스크를 특정 큐로 고정
    task_routes={
        'src.tasks.process_video': {
            'queue': config.WORK_QUEUE_NAME,
            'exchange': config.EXCHANGE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        }
    },

    # [워커 성능 최적화] FFmpeg 작업과 같은 무거운 연산에 최적화
    worker_concurrency=config.WORKER_CONCURRENCY,
    worker_prefetch_multiplier=1,      # 한 번에 한 작업만 가져와서 점유
    task_acks_late=True,               # 작업이 완전히 성공한 후 ACK 전송 (유실 방지)
    task_reject_on_worker_lost=True,   # 워커 다운 시 작업을 큐에 다시 넣음
    
    # [안정성] 프로세스 재시작 및 타임아웃
    worker_max_tasks_per_child=50,     # 메모리 누수 방지를 위한 주기적 자식 프로세스 재생성
    task_time_limit=900,               # 전체 작업 최대 15분 제한
    task_soft_time_limit=600,          # 10분 초과 시 소프트 경고/종료 시도
)
#test
if __name__ == "__main__":
    app.start()
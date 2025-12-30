import logging
import shutil
from pathlib import Path
from celery import Celery
from celery.signals import worker_ready
from kombu import Queue, Exchange
from src.config import config

# 로거 설정
logger = logging.getLogger(__name__)

# ---------------------------------------------------------------------------
# 1. Celery App 인스턴스화
# ---------------------------------------------------------------------------
app = Celery(
    'bukae_worker',
    broker=config.BROKER_URL,
    include=['src.tasks']
)

# ---------------------------------------------------------------------------
# 2. 인프라 구조 정의 (Spring Boot와 1:1 매칭 및 내부 전용 익스체인지)
# ---------------------------------------------------------------------------
# Java 공용 익스체인지
studio_exchange = Exchange(name=config.EXCHANGE_NAME, type='topic', durable=True)

# Python 내부 알림 위임용 익스체인지 (Light 워커 전용 우체통)
internal_exchange = Exchange(name='python.internal', type='direct', durable=True)

DLX_EXCHANGE_NAME = "studio.dlx"

# ---------------------------------------------------------------------------
# 3. 큐 정의 (역할 분리 핵심 ✨)
# ---------------------------------------------------------------------------
task_queues = [
    # [A] 영상 작업 큐 (Heavy 워커가 구독)
    Queue(
        name=config.WORK_QUEUE_NAME,
        exchange=studio_exchange,
        routing_key=config.WORK_ROUTING_KEY,
        queue_arguments={
            "x-queue-mode": "lazy",
            "x-dead-letter-exchange": DLX_EXCHANGE_NAME,
            "x-dead-letter-routing-key": f"{config.WORK_QUEUE_NAME}.dlq"
        }
    ),
    # [B] Python 내부 알림 위임 큐 (Light 워커가 구독 ✨)
    # Java와 큐 경합을 방지하기 위해 별도의 내부 큐를 사용합니다.
    Queue(
        name="python.internal.status.queue",
        exchange=internal_exchange,
        routing_key="status.dispatch"
    ),
    # [C] Java 상태 수신용 큐 (Python은 '선언'만 하고 '구독'하지 않음)
    Queue(
        name=config.STATUS_QUEUE_NAME,
        exchange=studio_exchange,
        routing_key=config.STATUS_ROUTING_KEY,
        queue_arguments={
            "x-queue-mode": "lazy",
            "x-dead-letter-exchange": DLX_EXCHANGE_NAME,
            "x-dead-letter-routing-key": f"{config.STATUS_QUEUE_NAME}.dlq"
        }
    )
]

# ---------------------------------------------------------------------------
# 4. 상세 구성 (라우팅 및 리소스 최적화)
# ---------------------------------------------------------------------------
app.conf.update(
    task_queues=task_queues,
    
    # [라우팅 전략]
    task_routes={
        # 영상 처리: Heavy 큐로 전송
        'tasks.process_video': {
            'queue': config.WORK_QUEUE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        },
        # 알림 요청: Light 워커만 보는 내부 큐로 전송하여 Java와의 가로채기 방지
        'tasks.send_notification': {
            'queue': 'python.internal.status.queue',
            'routing_key': 'status.dispatch',
        }
    },

    # [운영 안전장치]
    worker_concurrency=config.WORKER_CONCURRENCY,
    
    # [기본값 설정]
    task_default_queue=config.WORK_QUEUE_NAME,
    task_default_exchange=config.EXCHANGE_NAME,
    task_default_routing_key=config.WORK_ROUTING_KEY,
    
    # [안정성 규격]
    task_serializer='json',
    accept_content=['json'],
    result_serializer='json',
    task_ignore_result=True,
    worker_prefetch_multiplier=1,
    task_acks_late=True,
    task_reject_on_worker_lost=True,
    
    # [타임아웃]
    task_soft_time_limit=900,
    task_time_limit=1200,
    worker_max_tasks_per_child=10,
    
    broker_connection_retry_on_startup=True,
    timezone='Asia/Seoul',
    enable_utc=True,
)

# ---------------------------------------------------------------------------
# 5. [장애 대응] 임시 리소스 누수 방지 (Startup Cleanup)
# ---------------------------------------------------------------------------
@worker_ready.connect
def cleanup_temp_dir(sender, **kwargs):
    temp_dir = Path(config.TEMP_DIR)
    if temp_dir.exists():
        logger.info(f"🧹 [Startup] 임시 디렉토리 청소 시작: {temp_dir}")
        try:
            for item in temp_dir.iterdir():
                if item.is_dir():
                    shutil.rmtree(item)
                else:
                    item.unlink()
            logger.info("✅ [Startup] 임시 디렉토리 정리 완료.")
        except Exception as e:
            logger.error(f"❌ [Startup] 임시 디렉토리 정리 실패: {e}")

if __name__ == "__main__":
    app.start()
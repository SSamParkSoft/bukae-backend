import logging
import shutil
from pathlib import Path
from celery import Celery
from celery.signals import worker_ready
from kombu import Queue, Exchange
from src.config import config

logger = logging.getLogger(__name__)

# ---------------------------------------------------------------------------
# 1. Celery App 인스턴스화
# ---------------------------------------------------------------------------
app = Celery(
    'bukae_worker',
    broker=config.BROKER_URL,
    include=['src.tasks'] # include 경로와 task_routes 이름은 일치해야 함
)

# ---------------------------------------------------------------------------
# 2. 인프라 구조 정의 (Spring Boot와 1:1 매칭)
# ---------------------------------------------------------------------------
# Java가 사용하는 Topic Exchange 명시
studio_exchange = Exchange(
    name=config.EXCHANGE_NAME,
    type='topic',
    durable=True
)

DLX_EXCHANGE_NAME = "studio.dlx"

# ---------------------------------------------------------------------------
# 3. 큐 정의 (Java Config와 완벽 동기화)
# ---------------------------------------------------------------------------
task_queues = [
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
# 4. 상세 구성 (장애 방지 최강화)
# ---------------------------------------------------------------------------
app.conf.update(
    task_queues=task_queues,
    
    # [핵심 리팩토링] 로그에 찍힌 태스크 이름 'tasks.process_video'와 100% 일치시켜야 함
    task_routes={
        'tasks.process_video': {
            'queue': config.WORK_QUEUE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        },
        'tasks.send_notification': {
            'queue': config.STATUS_QUEUE_NAME,
            'routing_key': config.STATUS_ROUTING_KEY,
        }
    },

    # [운영 안전장치] 정의되지 않은 큐를 자동으로 생성하지 않음 (설정 오류 즉시 발견용)
    task_create_missing_queues=False,

    # [t3.small 보호] 코드 레벨에서 컨커런시 강제 (배포 환경 변수 우선 적용)
    worker_concurrency=config.WORKER_CONCURRENCY,
    task_default_queue=config.WORK_QUEUE_NAME,
    task_default_exchange=config.EXCHANGE_NAME,
    task_default_routing_key=config.WORK_ROUTING_KEY,
    
    # 기타 안정성 설정
    task_serializer='json',
    accept_content=['json'],
    result_serializer='json',
    task_ignore_result=True,
    worker_prefetch_multiplier=1,
    task_acks_late=True,
    task_reject_on_worker_lost=True,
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
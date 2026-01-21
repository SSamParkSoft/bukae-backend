import logging
import shutil
from pathlib import Path
from celery import Celery
from celery.signals import worker_ready
from kombu import Queue, Exchange
from src.config import config

# 로거 설정
logger = logging.getLogger(__name__)

"""
[Worker Application Entry Point]
이 모듈은 Celery 애플리케이션의 핵심 설정을 정의합니다.
Spring Boot(API Server)와의 메시지 규격을 맞추고, 리소스 제약을 고려한 큐 분리 전략을 구현합니다.

* 핵심 전략:
1. Heavy Worker (영상 처리): CPU/RAM 집약적. t3.small의 한계를 고려해 동시성(Concurrency)을 1로 제한.
2. Light Worker (상태 알림): Network I/O 집약적. Gevent를 사용하여 단일 프로세스에서 높은 처리량 확보.
"""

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
# Java 공용 익스체인지 (Topic 방식)
# - API Server가 이 익스체인지로 작업 요청을 발행합니다.
studio_exchange = Exchange(name=config.EXCHANGE_NAME, type='topic', durable=True)

# Python 내부 알림 위임용 익스체인지 (Direct 방식)
# - Heavy Worker가 작업 상태(처리중, 완료 등)를 이 곳으로 발행하면,
#   Light Worker가 이를 수신하여 API Server로 최종 전송(HTTP/AMQP)합니다.
# - 목적: Heavy Worker의 인코딩 루프가 네트워크 I/O로 인해 블로킹되는 현상을 방지.
internal_exchange = Exchange(name=config.INTERNAL_EXCHANGE_NAME, type='direct', durable=True)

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
        },
        # [Priority] GPU 워커에게 우선순위를 부여 (Active-Standby 패턴 구현)
        # GPU Enabled Worker: Priority 10 (High)
        # CPU Only Worker: Priority 1 (Low) - GPU 워커가 없거나 바쁠 때만 처리
        consumer_arguments={
            "x-priority": 10 if config.USE_GPU_ACCELERATION else 1
        }
    ),
    # [B] Python 내부 알림 위임 큐 (Light 워커 전용) ✨
    # - Heavy Worker -> (내부 Queue) -> Light Worker -> (외부 API Server) 흐름을 담당합니다.
    # - Java 백엔드 큐(status.queue)와 물리적으로 분리하여, 알림 트래픽이 작업 할당을 방해하지 않도록 합니다.
    Queue(
        name=config.INTERNAL_STATUS_QUEUE_NAME,
        exchange=internal_exchange,
        routing_key=config.INTERNAL_STATUS_ROUTING_KEY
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
        'tasks.process_auto_video': {
            'queue': config.WORK_QUEUE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        },
        'tasks.process_user_video': {
            'queue': config.WORK_QUEUE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        },
        # 알림 요청: Light 워커만 보는 내부 큐로 전송하여 Java와의 가로채기 방지
        'tasks.update_status': {
            'queue': config.INTERNAL_STATUS_QUEUE_NAME,
            'routing_key': config.INTERNAL_STATUS_ROUTING_KEY,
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
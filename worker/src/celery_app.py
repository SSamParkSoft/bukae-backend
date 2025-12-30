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
# 2. 인프라 구조 정의 (Spring Boot와 1:1 매칭)
# ---------------------------------------------------------------------------
# Java: TopicExchange(exchangeName, true, false)
studio_exchange = Exchange(
    name=config.EXCHANGE_NAME,
    type='topic',
    durable=True
)

# Java: DLX_EXCHANGE = "studio.dlx"
DLX_EXCHANGE_NAME = "studio.dlx"
dlx_exchange = Exchange(name=DLX_EXCHANGE_NAME, type='topic', durable=True)

# ---------------------------------------------------------------------------
# 3. 큐 정의 (Java의 createLazyQueue 로직과 완벽 동기화)
# ---------------------------------------------------------------------------
task_queues = [
    # [영상 작업 큐] - Heavy Worker 전용
    Queue(
        name=config.WORK_QUEUE_NAME,
        exchange=studio_exchange,
        routing_key=config.WORK_ROUTING_KEY,
        queue_arguments={
            "x-queue-mode": "lazy",               # t3.small 메모리 보호를 위해 디스크 우선 사용
            "x-dead-letter-exchange": DLX_EXCHANGE_NAME,
            "x-dead-letter-routing-key": f"{config.WORK_QUEUE_NAME}.dlq"
        }
    ),
    # [상태 업데이트 큐] - Light Worker 전용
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
# 4. 상세 구성 (Performance & Reliability Tuning)
# ---------------------------------------------------------------------------
app.conf.update(
    task_queues=task_queues,
    
    # [직렬화] Java <-> Python 호환성을 위한 JSON 규격 강제
    task_serializer='json',
    accept_content=['json'],
    result_serializer='json',
    
    # [최적화] 상태는 DB/Cache로 별도 관리하므로 Celery Result Backend는 비활성화
    # t3.small의 I/O와 메모리 자원을 절약합니다.
    task_ignore_result=True,
    
    # [라우팅] 특정 태스크를 특정 큐로 고정 (배포 스크립트의 -Q 옵션과 연동)
    task_routes={
        'src.tasks.process_video': {
            'queue': config.WORK_QUEUE_NAME,
            'routing_key': config.WORK_ROUTING_KEY,
        },
        'src.tasks.send_notification': {
            'queue': config.STATUS_QUEUE_NAME,
            'routing_key': config.STATUS_ROUTING_KEY,
        }
    },

    # [운영 안정성]
    worker_prefetch_multiplier=1,      # 한 번에 하나의 작업만 가져와 메모리 폭사 방지
    task_acks_late=True,               # 작업 완료 직전에 Ack 수행 (유실 방지)
    task_reject_on_worker_lost=True,   # 워커 다운 시 작업을 큐에 자동 반환
    
    # [리소스 관리]
    # 영상 처리 특화 타임아웃 (t3.small은 인코딩이 느리므로 넉넉히 설정)
    task_soft_time_limit=900,          # 15분 (정리 로직 실행 기회)
    task_time_limit=1200,              # 20분 (강제 종료)
    worker_max_tasks_per_child=10,     # 메모리 누수 방지를 위한 주기적 자식 프로세스 재생성
    
    broker_connection_retry_on_startup=True,
    timezone='Asia/Seoul',
    enable_utc=True,
)

# ---------------------------------------------------------------------------
# 5. [장애 대응] 임시 리소스 누수 방지 (Startup Cleanup)
# ---------------------------------------------------------------------------
@worker_ready.connect
def cleanup_temp_dir(sender, **kwargs):
    """
    워커 기동 시 이전에 비정상 종료되며 남겨진 좀비 파일들을 정리합니다.
    t3.small의 작은 디스크 용량을 보호하기 위한 필수 로직입니다.
    """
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
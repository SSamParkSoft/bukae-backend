from src.celery_app import app
from src.services.notification import Notifier
from src.logger import get_logger

logger = get_logger(__name__)

# ---------------------------------------------------------------------------
# 상태 업데이트 전용 태스크 (worker-light 전용)
# ---------------------------------------------------------------------------
@app.task(name='tasks.update_status', bind=True, max_retries=5)
def update_status_task(self, payload: dict):
    """
    상태 알림 발송 위임 태스크
    
    worker-light 프로세스(Gevent)에서 실행되며, Heavy Worker의 상태 업데이트 메시지를
    Java API Server(RabbitMQ)로 중계합니다.
    """
    try:
        notifier = Notifier()
        notifier.execute_send(payload)
    except Exception as e:
        logger.error(f"🚨 [알림 전송 실패] 재시도 중... 사유: {e}", exc_info=True)
        # 5초 간격으로 최대 5번 재시도하여 Java 백엔드와의 동기화 보장
        raise self.retry(exc=e, countdown=5)

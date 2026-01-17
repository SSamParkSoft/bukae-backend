from src.celery_app import app
from src.services.notification import Notifier
from src.logger import get_logger

logger = get_logger(__name__)

# ---------------------------------------------------------------------------
# [Light Task] 상태 업데이트 전용 (worker-light 전용 프로세스)
# ---------------------------------------------------------------------------
@app.task(name='tasks.update_status', bind=True, max_retries=5)
def update_status_task(self, payload: dict):
    """
    [Task: 상태 알림 발송 위임]
    
    이 태스크는 `worker-light` 프로세스(Gevent Pool)에 의해 실행됩니다.
    Heavy Worker가 영상 처리 중 보내는 상태 업데이트 메시지를 수신하여
    최종적으로 Java API Server(RabbitMQ)로 전송하는 역할을 수행합니다.
    """
    try:
        notifier = Notifier()
        notifier.execute_send(payload)
    except Exception as e:
        logger.error(f"🚨 [알림 전송 실패] 재시도 중... 사유: {e}", exc_info=True)
        # 5초 간격으로 최대 5번 재시도하여 Java 백엔드와의 동기화 보장
        raise self.retry(exc=e, countdown=5)

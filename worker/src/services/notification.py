import logging
from datetime import datetime
from enum import Enum
from kombu import Exchange, Producer
from src.config import config

logger = logging.getLogger(__name__)

# [실무 팁] Java 백엔드의 StudioJobStatus Enum과 이름을 완전히 일치시킵니다.
class JobStatus(Enum):
    PENDING = "PENDING"
    PROCESSING = "PROCESSING"
    COMPLETED = "COMPLETED"  # SUCCESS 대신 Java와 매칭되는 COMPLETED 사용
    FAILED = "FAILED"

class Notifier:
    def __init__(self):
        # 환경 설정에서 교환기 및 라우팅 키 로드
        self.ex_name = str(config.EXCHANGE_NAME)
        self.rk_name = str(config.STATUS_ROUTING_KEY)
        
        self.exchange_obj = Exchange(
            name=self.ex_name, 
            type='topic', 
            durable=True
        )

    def send_status(self, task_id: str, status: str, payload: dict = None):
        """
        [핵심 수정] Java DTO(StudioJobStatusUpdateRequest) 규격에 맞게 
        JSON 구조를 평탄화(Flattening)하여 전송합니다.
        """
        if payload is None: 
            payload = {}
        
        # 순환 참조 방지를 위해 메서드 내부 로컬 임포트
        from src.celery_app import app
        
        # [데이터 매핑] detail 주머니를 없애고 Java 필드명과 1:1 매칭
        # Java DTO 필드명: jobId, status, resultVideoUrl, progressDetail, errorMessage
        message = {
            "jobId": str(task_id),
            "status": str(status),
            "resultVideoUrl": payload.get("videoUrl"),       # videoUrl -> resultVideoUrl
            "progressDetail": payload.get("msg") or payload.get("progress"),
            "errorMessage": payload.get("error"),            # error -> errorMessage
            "timestamp": datetime.utcnow().isoformat()
        }
        
        try:
            with app.pool.acquire(block=True) as conn:
                producer = Producer(conn)
                producer.publish(
                    message,
                    exchange=self.ex_name,
                    routing_key=self.rk_name,
                    declare=[self.exchange_obj],
                    serializer='json',
                    retry=True,
                    retry_policy={
                        'interval_start': 0.5,
                        'interval_step': 1,
                        'interval_max': 3,
                        'max_retries': 3,
                    },
                    delivery_mode=2  # Persistent (메시지 영속성 보장)
                )
                logger.info(f"📡 [Status Update] {status} | Job: {task_id}")
                
        except Exception as e:
            # 알림 전송 실패가 메인 영상 처리 로직을 중단시키지 않도록 예외 캡처만 수행
            logger.error(f"🚨 [MQ-NOTIFY-ERROR] 상태 전송 실패: {e} | Job: {task_id}")

    def progress(self, task_id: str, percent: int, msg: str):
        """작업 진행률 및 상세 메시지 업데이트"""
        self.send_status(task_id, JobStatus.PROCESSING.value, {
            "progress": percent, 
            "msg": msg
        })

    def success(self, task_id: str, video_url: str):
        """작업 완료 통지 (Java 백엔드 규격에 맞춤)"""
        # [수정] 자바가 요구하는 resultVideoUrl 필드를 위해 videoUrl 키를 사용
        self.send_status(task_id, JobStatus.COMPLETED.value, {
            "videoUrl": video_url,
            "msg": "영상 생성 완료"
        })

    def failure(self, task_id: str, error_msg: str):
        """작업 실패 통지 (에러 메시지 포함)"""
        self.send_status(task_id, JobStatus.FAILED.value, {
            "error": error_msg,
            "msg": "처리 중 오류 발생"
        })
import os
import logging
from dataclasses import dataclass, field

logger = logging.getLogger(__name__)

@dataclass(frozen=True)
class Config:
    """
    [현업 실무급 설정 관리자]
    - Type Casting: 환경변수(문자열)를 숫자형 등으로 자동 변환
    - Validation: 필수 설정값 누락 시 경고 로그 발생
    """

    # 1. RabbitMQ / Celery 설정
    BROKER_URL: str = os.getenv('CELERY_BROKER_URL') or os.getenv('AMQP_URL', 'amqp://guest:guest@localhost:5672/')
    EXCHANGE_NAME: str = os.getenv('RABBITMQ_EXCHANGE_NAME', 'studio.exchange')
    WORK_QUEUE_NAME: str = os.getenv('RABBITMQ_WORK_QUEUE_NAME', 'studio.work.queue')
    WORK_ROUTING_KEY: str = os.getenv('RABBITMQ_WORK_ROUTING_KEY', 'studio.work.create')
    STATUS_ROUTING_KEY: str = os.getenv('RABBITMQ_STATUS_ROUTING_KEY', 'studio.status.update')

    # 2. 성능 튜닝 관련 (문자열 -> 정수 변환)
    WORKER_CONCURRENCY: int = int(os.getenv('WORKER_CONCURRENCY', '1'))

    # 3. Supabase 설정
    SUPABASE_URL: str = os.getenv('SUPABASE_URL', '')
    SUPABASE_KEY: str = os.getenv('SUPABASE_KEY', '')
    SUPABASE_BUCKET_NAME: str = os.getenv('SUPABASE_BUCKET_NAME', 'videos')

    # 4. 경로 설정
    TEMP_DIR: str = os.getenv('TEMP_DIR', '/workspace/temp')
    DEFAULT_FONT_PATH: str = os.getenv(
        'DEFAULT_FONT_PATH', 
        '/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf'
    )

    def __post_init__(self):
        """설정값 로드 후 검증"""
        missing = []
        if not self.SUPABASE_URL: missing.append("SUPABASE_URL")
        if not self.SUPABASE_KEY: missing.append("SUPABASE_KEY")
        
        if missing:
            print(f"⚠️ [Config] 필수 환경변수 누락: {', '.join(missing)}")
            print("⚠️ [Config] 일부 기능이 정상 작동하지 않을 수 있습니다.")

# 전역 인스턴스 생성
config = Config()
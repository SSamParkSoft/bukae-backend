import os
from dataclasses import dataclass

@dataclass(frozen=True)
class Config:
    """
    [환경 설정 클래스]
    .env 파일에서 로드된 환경변수들을 Python 객체로 매핑합니다.
    Java(Spring Boot)의 application.properties 설정과 정확히 일치해야 통신이 가능합니다.
    """

    # ... (RabbitMQ, Exchange, Queue 설정은 그대로 유지) ...
    BROKER_URL: str = os.getenv('AMQP_URL', 'amqp://guest:guest@rabbitmq:5672/')
    EXCHANGE_NAME: str = os.getenv('RABBITMQ_EXCHANGE_NAME', 'studio.exchange')
    WORK_QUEUE_NAME: str = os.getenv('RABBITMQ_WORK_QUEUE_NAME', 'studio.work.queue')
    WORK_ROUTING_KEY: str = os.getenv('RABBITMQ_WORK_ROUTING_KEY', 'studio.work.create')
    STATUS_QUEUE_NAME: str = os.getenv('RABBITMQ_STATUS_QUEUE_NAME', 'studio.status.queue')
    STATUS_ROUTING_KEY: str = os.getenv('RABBITMQ_STATUS_ROUTING_KEY', 'studio.status.update')

    # ==========================================================================
    # ☁️ 5. Storage & Paths (파일 저장소 및 경로)
    # ==========================================================================
    SUPABASE_URL: str = os.getenv('SUPABASE_URL', '')
    
    # [🚨 수정 완료] 환경변수 이름을 SUPABASE_KEY로 변경 (Secrets와 일치시킴)
    SUPABASE_KEY: str = os.getenv('SUPABASE_KEY', '')
    
    SUPABASE_BUCKET_NAME: str = os.getenv('SUPABASE_BUCKET_NAME', 'bukae-files')
    
    # [로컬 작업 경로]
    TEMP_DIR: str = "/workspace/temp"
    
    # [폰트 경로]
    # src/config.py
    DEFAULT_FONT_PATH: str = os.getenv(
        'DEFAULT_FONT_PATH', 
        '/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf' # 도커 패키지 설치 기본 경로
    )

# 전역에서 사용할 설정 인스턴스 생성
config = Config()
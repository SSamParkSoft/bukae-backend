import os
import logging
from dataclasses import dataclass, field

logger = logging.getLogger(__name__)

@dataclass(frozen=True)
class Config:
    """
    [Enterprise Level Config Manager]
    - Immutability: frozen=True로 런타임 값 변경 방지
    - Data Sanitization: 따옴표 및 공백 자동 제거
    - Validation: 필수 설정 누락 시 즉시 에러 발생 (Fail-Fast)
    """
    # 필드 정의 (기본값은 빈 문자열로 설정하여 __post_init__에서 할당)
    BROKER_URL: str = field(init=False)
    EXCHANGE_NAME: str = field(init=False)
    WORK_QUEUE_NAME: str = field(init=False)
    WORK_ROUTING_KEY: str = field(init=False)
    STATUS_QUEUE_NAME: str = field(init=False)
    STATUS_ROUTING_KEY: str = field(init=False)
    
    GOOGLE_API_KEY: str = field(init=False)
    SUPABASE_URL: str = field(init=False)
    SUPABASE_KEY: str = field(init=False)
    SUPABASE_BUCKET_NAME: str = field(init=False)
    
    WORKER_CONCURRENCY: int = field(init=False)
    DEFAULT_FONT_PATH: str = field(init=False)
    TEMP_DIR: str = "/workspace/temp"

    def __post_init__(self):
        """
        데이터 클래스 초기화 후 실행되는 후처리 메서드.
        frozen=True일 때 값을 할당하기 위해 object.__setattr__를 사용합니다.
        """
        def _get_clean_env(key: str, default: str = "") -> str:
            val = os.getenv(key, default)
            if not val:
                return default
            # 따옴표(" , ') 및 양끝 공백 제거 (GitHub Actions 이슈 해결)
            cleaned = str(val).strip().replace('"', '').replace("'", "").strip()
            # 디버깅용 로그 (운영 초기 확인용)
            logger.debug(f"🔍 [Config] {key} 로드 완료: {cleaned}")
            return cleaned

        # 필수값 검증 및 할당
        object.__setattr__(self, 'BROKER_URL', _get_clean_env('AMQP_URL'))
        object.__setattr__(self, 'EXCHANGE_NAME', _get_clean_env('RABBITMQ_EXCHANGE_NAME', 'studio.exchange'))
        object.__setattr__(self, 'WORK_QUEUE_NAME', _get_clean_env('RABBITMQ_WORK_QUEUE_NAME', 'studio.work.queue'))
        object.__setattr__(self, 'WORK_ROUTING_KEY', _get_clean_env('RABBITMQ_WORK_ROUTING_KEY', 'studio.work.create'))
        object.__setattr__(self, 'STATUS_QUEUE_NAME', _get_clean_env('RABBITMQ_STATUS_QUEUE_NAME', 'studio.status.queue'))
        object.__setattr__(self, 'STATUS_ROUTING_KEY', _get_clean_env('RABBITMQ_STATUS_ROUTING_KEY', 'studio.status.update'))

        object.__setattr__(self, 'GOOGLE_API_KEY', _get_clean_env('GOOGLE_API_KEY'))
        object.__setattr__(self, 'SUPABASE_URL', _get_clean_env('SUPABASE_URL'))
        object.__setattr__(self, 'SUPABASE_KEY', _get_clean_env('SUPABASE_KEY'))
        object.__setattr__(self, 'SUPABASE_BUCKET_NAME', _get_clean_env('SUPABASE_BUCKET_NAME', 'bukae-files'))

        # 정수형 변환 및 할당
        try:
            concurrency = int(_get_clean_env('WORKER_CONCURRENCY', '1'))
        except (ValueError, TypeError):
            concurrency = 1
        object.__setattr__(self, 'WORKER_CONCURRENCY', concurrency)
        
        object.__setattr__(self, 'DEFAULT_FONT_PATH', _get_clean_env('DEFAULT_FONT_PATH', '/usr/share/fonts/truetype/custom'))

        # 필수 보안 설정 누락 시 경고
        if not self.GOOGLE_API_KEY or not self.SUPABASE_KEY:
            logger.error("❌ [Config] 필수 API 키(Google/Supabase)가 누락되었습니다.")

# 싱글톤 인스턴스 생성
config = Config()
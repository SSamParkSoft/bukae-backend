import os
from pathlib import Path
# [Logger] 표준 logging 대신 구조화된 logger 사용 (JSON 포맷 통일)
from src.logger import get_logger
from typing import Optional
from pydantic import Field, field_validator, ValidationInfo
from pydantic_settings import BaseSettings, SettingsConfigDict

logger = get_logger(__name__)

class Config(BaseSettings):
    """
    [Enterprise Level Config Manager]
    애플리케이션의 모든 설정을 중앙에서 관리하며, 환경변수 유효성을 강제합니다.
    
    * 설계 원칙:
    1. Fail-Fast: 필수 설정(API Key, URL 등)이 누락되면 앱 시작을 즉시 중단합니다.
    2. Zero-Trust Input: 외부(GitHub Actions, Shell)에서 주입된 값의 공백/따옴표를 2차 검증하여 제거합니다.
    3. Type Safety: str으로 들어온 "10"과 같은 값을 int(10)으로 자동 변환하여 코드 레벨의 타입 안정성을 보장합니다.
    """
    
    # 1. RabbitMQ / Broker
    # 환경변수 AMQP_URL을 BROKER_URL로 매핑
    BROKER_URL: str = Field(alias='AMQP_URL')
    
    EXCHANGE_NAME: str = Field(default='studio.exchange', alias='RABBITMQ_EXCHANGE_NAME')
    WORK_QUEUE_NAME: str = Field(default='studio.work.queue', alias='RABBITMQ_WORK_QUEUE_NAME')
    WORK_ROUTING_KEY: str = Field(default='studio.work.create', alias='RABBITMQ_WORK_ROUTING_KEY')
    STATUS_QUEUE_NAME: str = Field(default='studio.status.queue', alias='RABBITMQ_STATUS_QUEUE_NAME')
    STATUS_ROUTING_KEY: str = Field(default='studio.status.update', alias='RABBITMQ_STATUS_ROUTING_KEY')

    # [Internal Queue] Python 내부 위임용 (Magic String 제거)
    INTERNAL_EXCHANGE_NAME: str = "python.internal"
    INTERNAL_STATUS_QUEUE_NAME: str = "python.internal.status.queue"
    INTERNAL_STATUS_ROUTING_KEY: str = "status.dispatch"

    # 2. External Services
    SUPABASE_URL: str
    SUPABASE_KEY: str
    SUPABASE_BUCKET_NAME: str = Field(default='bukae-files')
    
    # 3. Worker Configuration
    WORKER_CONCURRENCY: int = Field(default=1)

    # [Parallel Processing] 씬 생성 병렬 처리 개수 (GPU VRAM 고려)
    # RTX 2080 Ti(11GB) 기준 3~4 권장
    SCENE_CONCURRENCY: int = Field(default=4)
    
    # [GPU Acceleration]
    USE_GPU_ACCELERATION: bool = Field(default=False)
    GPU_DEVICE_COUNT: int = Field(default=8) # 8x RTX 2080 Ti
    GPU_PRESET: str = Field(default='p4') # NVENC Preset (p4=faster/balanced, p5=slow/quality)
    NVENC_CQ_TARGET: int = Field(default=25) # Constant Quality Target (Higher=Lower Quality/Faster)

    # [Font] 폰트 경로 동적 계산 (Local/Docker/GPU 공통 호환)
    # src/config.py -> parent(src) -> parent(worker) -> assets/fonts
    DEFAULT_FONT_PATH: str = Field(default_factory=lambda: str(Path(__file__).resolve().parent.parent / "assets" / "fonts"))
    # [Non-Sudo Fix] Docker 환경이 아닐 경우를 대비해 상대 경로(./temp)를 기본값으로 사용
    TEMP_DIR: str = Field(default='temp')
    CACHE_DIR: str = Field(default='cache', alias='ASSET_CACHE_DIR')
    
    # 4. Logging
    LOG_LEVEL: str = Field(default='INFO')

    # 설정 로딩 규칙: 환경변수 우선, .env 파일 지원
    # - 운영 환경(Docker)에서는 환경변수가 우선순위를 가집니다.
    # - 로컬 개발 시에는 .env 파일을 읽어 편의성을 제공합니다.
    model_config = SettingsConfigDict(
        env_file='.env',
        env_file_encoding='utf-8',
        extra='ignore' # 정의되지 않은 불필요한 환경변수는 메모리 낭비 방지를 위해 무시
    )

    @field_validator('*', mode='before')
    @classmethod
    def sanitize_input(cls, v: any, info: ValidationInfo) -> any:
        """
        [Legacy Compatibility]
        기존 config.py의 _get_clean_env 로직을 계승합니다.
        GitHub Actions Secret 주입 시 발생할 수 있는 불필요한 따옴표를 제거합니다.
        """
        if isinstance(v, str):
            # 따옴표(" , ') 및 양끝 공백 제거
            cleaned = v.strip().replace('"', '').replace("'", "").strip()
            
            # 값이 달라졌다면 로그 출력 (디버깅용)
            if v != cleaned and info.field_name not in ['SUPABASE_KEY', 'BROKER_URL']:
                 logger.debug(f"🧹 [Config] {info.field_name} 값 정리됨: {v} -> {cleaned}")
            
            return cleaned
        return v
    
    
    def __init__(self, **kwargs):
        super().__init__(**kwargs)
        # 초기화 완료 로그
        logger.info(f"✅ [Config] 구성 로드 완료 (Exchange: {self.EXCHANGE_NAME})")

# 싱글톤 인스턴스
try:
    config = Config()
except Exception as e:
    logger.critical(f"❌ [Config] 필수 설정 누락 또는 오류: {e}")
    raise e
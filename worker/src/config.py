import os
import json
from pathlib import Path
from urllib.parse import quote
from src.logger import get_logger
from typing import Optional, Annotated
from pydantic import Field, field_validator, ValidationInfo, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

try:
    from pydantic_settings import NoDecode
except ImportError:
    # Older pydantic-settings releases do not export NoDecode.
    # Keep the annotation shape stable so newer environments still disable
    # eager JSON decoding, while older environments fall back to the custom
    # validator below.
    class NoDecode:
        pass

logger = get_logger(__name__)

class Config(BaseSettings):
    """
    애플리케이션 설정 관리자
    
    환경변수 기반으로 설정을 로드하며 Pydantic을 통해 유효성을 검증합니다.
    주요 원칙:
    1. 필수 설정 누락 시 즉시 실행 중단 (Fail-Fast)
    2. 외부 입력값의 불필요한 공백 및 따옴표 자동 제거
    3. 타입 자동 변환 및 검증 (Type Safety)
    """

    
    # 1. RabbitMQ / Broker
    # 운영에서는 개별 접속 정보 또는 완성된 URL 둘 다 허용합니다.
    BROKER_URL: Optional[str] = Field(default=None, alias='AMQP_URL')
    RABBITMQ_HOST: Optional[str] = Field(default=None)
    RABBITMQ_PORT: int = Field(default=5672)
    RABBITMQ_DEFAULT_USER: Optional[str] = Field(default=None)
    RABBITMQ_DEFAULT_PASS: Optional[str] = Field(default=None)
    RABBITMQ_VIRTUAL_HOST: str = Field(default='/', alias='RABBITMQ_VIRTUAL_HOST')
    
    EXCHANGE_NAME: str = Field(default='studio.exchange', alias='RABBITMQ_EXCHANGE_NAME')
    WORK_QUEUE_NAME: str = Field(default='studio.work.queue', alias='RABBITMQ_WORK_QUEUE_NAME')
    WORK_ROUTING_KEY: str = Field(default='studio.work.create', alias='RABBITMQ_WORK_ROUTING_KEY')
    STATUS_QUEUE_NAME: str = Field(default='studio.status.queue', alias='RABBITMQ_STATUS_QUEUE_NAME')
    STATUS_ROUTING_KEY: str = Field(default='studio.status.update', alias='RABBITMQ_STATUS_ROUTING_KEY')

    # Python 내부 위임용 (Magic String 제거)
    INTERNAL_EXCHANGE_NAME: str = "python.internal"
    INTERNAL_STATUS_QUEUE_NAME: str = "python.internal.status.queue"
    INTERNAL_STATUS_ROUTING_KEY: str = "status.dispatch"

    # 2. External Services
    SUPABASE_URL: str
    SUPABASE_KEY: str
    SUPABASE_BUCKET_NAME: str = Field(default='bukae-files')
    
    # 3. Worker Configuration
    WORKER_CONCURRENCY: int = Field(default=1)

    # 병렬 처리 설정 (GPU VRAM 고려 RTX 2080 Ti 기준 4개 권장)
    SCENE_CONCURRENCY: int = Field(default=4)
    
    # GPU 가속 설정
    USE_GPU_ACCELERATION: bool = Field(default=False)
    GPU_DEVICE_COUNT: int = Field(default=8)
    GPU_ALLOWED_IDS: Annotated[list[int], NoDecode] = Field(default_factory=list)
    GPU_PRESET: str = Field(default='p4') # NVENC Preset (p4=faster/balanced, p5=slow/quality)
    NVENC_CQ_TARGET: int = Field(default=25) # Constant Quality Target (Higher=Lower Quality/Faster)

    # 폰트 경로 (Local/Docker/GPU 호환)
    DEFAULT_FONT_PATH: str = Field(default_factory=lambda: str(Path(__file__).resolve().parent.parent / "assets" / "fonts"))
    # 임시 및 캐시 디렉토리
    TEMP_DIR: str = Field(default='temp')
    CACHE_DIR: str = Field(default='cache', alias='ASSET_CACHE_DIR')
    
    # Watermark Settings
    ENABLE_WATERMARK: bool = Field(default=True)
    WATERMARK_PATH: str = Field(default_factory=lambda: str(Path(__file__).resolve().parent.parent / "assets" / "watermark-white.png"))

    # 4. Logging
    LOG_LEVEL: str = Field(default='INFO')

    # 설정 로딩: 환경변수 우선, .env 파일 지원
    # 운영 환경(Docker)에서는 환경변수가, 로컬 개발 시에는 .env 파일이 사용됩니다.
    model_config = SettingsConfigDict(
        env_file='.env',
        env_file_encoding='utf-8',
        extra='ignore' # 정의되지 않은 불필요한 환경변수는 메모리 낭비 방지를 위해 무시
    )

    @field_validator('*', mode='before')
    @classmethod
    def sanitize_input(cls, v: any, info: ValidationInfo) -> any:
        """
        환경변수 입력값 정제
        GitHub Actions 등 외부 주입 시 발생할 수 있는 따옴표나 불필요한 공백을 제거합니다.
        """

        if isinstance(v, str):
            # 따옴표(" , ') 및 양끝 공백 제거
            cleaned = v.strip().replace('"', '').replace("'", "").strip()
            
            # 값이 달라졌다면 로그 출력 (디버깅용)
            if v != cleaned and info.field_name not in ['SUPABASE_KEY', 'BROKER_URL']:
                 logger.debug(f"🧹 [Config] {info.field_name} 값 정리됨: {v} -> {cleaned}")
            
            return cleaned
        return v

    @field_validator('GPU_ALLOWED_IDS', mode='before')
    @classmethod
    def parse_gpu_allowed_ids(cls, v: any) -> list[int]:
        """
        공유 GPU 서버에서 사용할 "물리 GPU ID" 목록을 파싱합니다.
        우선순위:
        1. GPU_ALLOWED_IDS
        2. CUDA_VISIBLE_DEVICES
        3. GPU_DEVICE_COUNT 기반 0..N-1
        """
        if isinstance(v, list):
            return [int(item) for item in v]

        if isinstance(v, str) and v.strip():
            raw = v.strip()
            if raw.startswith("[") and raw.endswith("]"):
                try:
                    decoded = json.loads(raw)
                    if isinstance(decoded, list):
                        return [int(item) for item in decoded]
                except (TypeError, ValueError, json.JSONDecodeError):
                    pass

            return [int(item.strip()) for item in raw.split(",") if item.strip()]

        visible_devices = os.getenv("CUDA_VISIBLE_DEVICES", "").strip()
        if visible_devices:
            return [int(item.strip()) for item in visible_devices.split(",") if item.strip()]

        gpu_count = int(os.getenv("GPU_DEVICE_COUNT", "8") or "8")
        return list(range(max(gpu_count, 1)))

    @model_validator(mode='after')
    def finalize_broker_url(self):
        if self.BROKER_URL:
            return self

        missing_fields = [
            field_name for field_name in [
                'RABBITMQ_HOST',
                'RABBITMQ_DEFAULT_USER',
                'RABBITMQ_DEFAULT_PASS',
            ] if not getattr(self, field_name)
        ]
        if missing_fields:
            missing = ", ".join(missing_fields)
            raise ValueError(
                f"RabbitMQ connection settings are incomplete. "
                f"Provide AMQP_URL or set: {missing}"
            )

        self.BROKER_URL = self._build_broker_url()
        return self

    def _build_broker_url(self) -> str:
        user = quote(str(self.RABBITMQ_DEFAULT_USER), safe='')
        password = quote(str(self.RABBITMQ_DEFAULT_PASS), safe='')
        host = str(self.RABBITMQ_HOST)
        port = int(self.RABBITMQ_PORT)
        vhost = self._encode_vhost(self.RABBITMQ_VIRTUAL_HOST)
        return f"amqp://{user}:{password}@{host}:{port}/{vhost}"

    @staticmethod
    def _encode_vhost(vhost: Optional[str]) -> str:
        raw = (vhost or '/').strip()
        if raw in ('', '/'):
            return '%2F'
        return quote(raw.lstrip('/'), safe='')
    
    
    def __init__(self, **kwargs):
        super().__init__(**kwargs)
        self.GPU_DEVICE_COUNT = len(self.GPU_ALLOWED_IDS) if self.GPU_ALLOWED_IDS else self.GPU_DEVICE_COUNT
        # 초기화 완료 로그
        logger.info(
            f"✅ [Config] 구성 로드 완료 (Exchange: {self.EXCHANGE_NAME}, "
            f"Allowed GPUs: {self.GPU_ALLOWED_IDS})"
        )

# 싱글톤 인스턴스
try:
    config = Config()
except Exception as e:
    logger.critical(f"❌ [Config] 필수 설정 누락 또는 오류: {e}")
    raise e

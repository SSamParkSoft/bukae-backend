from pydantic import BaseModel, field_validator, ValidationInfo
from typing import List, Optional, Literal

# ==============================================================================
# 📌 1. 공통 데이터 모델 (Common)
#    - 좌표, 크기, 변환 정보 등 여러 곳에서 재사용되는 구조
# ==============================================================================

class Anchor(BaseModel):
    """
    요소의 기준점 (Anchor Point)
    - 범위: 0.0 ~ 1.0
    - 예: (0.5, 0.5)는 정중앙, (0.0, 0.0)은 좌상단
    """
    x: float
    y: float

class Transform(BaseModel):
    """
    객체의 위치, 크기, 회전, 스케일 정보
    - 프론트엔드(Fabric.js)의 Transform 정보를 그대로 담음
    """
    x: float                # 캔버스 상의 X 좌표 (Pixel)
    y: float                # 캔버스 상의 Y 좌표 (Pixel)
    width: float            # 원본 너비
    height: float           # 원본 높이
    scaleX: float = 1.0     # 가로 확대 배율
    scaleY: float = 1.0     # 세로 확대 배율
    rotation: float = 0.0   # 회전 각도 (Radian 단위)
    anchor: Anchor          # 기준점 객체

# ==============================================================================
# ⚙️ 2. 렌더링 설정 및 스타일 (Components)
#    - 해상도, 영상 품질, 텍스트 스타일, 트랜지션 등
# ==============================================================================

class Resolution(BaseModel):
    """영상 해상도 (너비 x 높이)"""
    width: int
    height: int

class RenderSettings(BaseModel):
    """
    전체 영상 렌더링 옵션 (Global Settings)
    - 해상도, FPS, 코덱, 배경색 등 기술적 설정
    """
    resolution: Resolution
    fps: int = 30
    playbackSpeed: float = 1.0
    outputFormat: str = "mp4"
    
    # [설정] Java에서 값이 없을 때 null을 보낼 수 있어 Optional로 선언
    codec: Optional[str] = "h264"
    bitrate: Optional[str] = "8M"
    
    backgroundColor: str = "#000000" # 기본 배경색: 검정

    # [검증 1] 코덱/비트레이트가 null(None)로 들어오면 기본값 강제 할당
    @field_validator('codec', 'bitrate', mode='before')
    @classmethod
    def set_default_if_none(cls, v: Optional[str], info: ValidationInfo) -> str:
        if v is None:
            if info.field_name == 'codec':
                return "h264"
            if info.field_name == 'bitrate':
                return "8M"
        return v

    # [검증 2] 재생 속도가 0.0이거나 null이면 1.0으로 보정 (FFmpeg 에러 방지)
    @field_validator('playbackSpeed', mode='before')
    @classmethod
    def validate_speed(cls, v):
        if v is None:
            return 1.0
        try:
            # 0.0 이거나 음수면 1.0으로 강제 설정
            if float(v) <= 0.001:
                return 1.0
        except (ValueError, TypeError):
            return 1.0
        return v

class Transition(BaseModel):
    """
    씬(Scene) 전환 효과 설정
    - type: 효과 종류 (fade, slide, zoom 등)
    - Java의 다형성 구조를 처리하기 위해 세부 속성은 Optional 처리
    """
    type: Literal['fade', 'slide', 'zoom', 'wipe', 'rotate', 'none'] = 'fade'
    duration: float = 0.5
    
    # slide/wipe용 방향 (left, right, up, down)
    direction: Optional[str] = None
    # zoom용 확대 배율
    scale: Optional[float] = None
    # rotate용 각도
    angle: Optional[int] = None

class FontStyle(BaseModel):
    """폰트 스타일 (패밀리, 크기, 굵기)"""
    family: str = "Arial"
    size: int = 48
    weight: str = "normal"
    style: str = "normal"

class Stroke(BaseModel):
    """글자 외곽선 (테두리) 설정"""
    enabled: bool = False
    color: str = "#000000"
    width: int = 0

class Shadow(BaseModel):
    """글자 그림자 설정"""
    enabled: bool = False
    color: str = "#000000"
    blur: int = 0
    offsetX: int = 0
    offsetY: int = 0

class TextOverlay(BaseModel):
    """
    자막(텍스트) 레이어 정보
    - 내용, 폰트, 색상, 위치 등
    """
    content: str
    visible: bool = True
    font: FontStyle
    color: str = "#ffffff"
    stroke: Stroke
    shadow: Shadow
    alignment: str = "center"
    transform: Transform

class ImageLayer(BaseModel):
    """
    이미지 레이어 정보
    - url: S3/Unsplash 등의 이미지 주소
    - fit: 화면 맞춤 방식 (cover: 꽉 채우기, contain: 다 보여주기)
    """
    url: str
    fit: Literal['cover', 'contain', 'fill'] = 'contain'
    transform: Transform

# ==============================================================================
# 🔊 3. 오디오 및 효과 (Audio & Effects)
# ==============================================================================

class BgmSettings(BaseModel):
    """배경음악(BGM) 설정"""
    enabled: bool = False
    url: Optional[str] = None # BGM 파일 URL
    volume: float = 0.3       # 볼륨 (0.0 ~ 1.0)
    fadeIn: float = 0.0       # 페이드인 시간 (초)
    fadeOut: float = 0.0      # 페이드아웃 시간 (초)

class VoiceSettings(BaseModel):
    """전역 음성(TTS) 설정"""
    enabled: bool = False
    volume: float = 1.0

class AudioWrapper(BaseModel):
    """오디오 설정 묶음 (BGM + Voice)"""
    bgm: BgmSettings
    voice: VoiceSettings

class SceneVoice(BaseModel):
    """개별 씬의 나레이션(TTS) 정보"""
    enabled: bool = False
    text: Optional[str] = None # 읽을 텍스트
    url: Optional[str] = None  # (선택) 미리 생성된 음성 파일 URL

# ==============================================================================
# 🎬 4. 씬 구조 (Scene Structure)
# ==============================================================================

class Scene(BaseModel):
    """
    하나의 장면(Scene)을 구성하는 정보
    - 순서, 지속시간, 전환효과, 이미지, 텍스트, 음성 등을 포함
    """
    sceneId: int
    order: int              # 재생 순서 (0부터 시작)
    duration: float         # 씬 지속 시간 (초)
    transition: Transition  # 다음 씬으로 넘어갈 때 효과
    image: ImageLayer       # 메인 이미지
    text: Optional[TextOverlay] = None # 자막 (없을 수 있음)
    voice: Optional[SceneVoice] = None # 나레이션 (없을 수 있음)
    effects: Optional[dict] = None     # 기타 특수효과 (파티클 등)

# ==============================================================================
# 📦 5. 최상위 요청 객체 (ROOT Payload)
# ==============================================================================

class EncodingRequest(BaseModel):
    """
    실제 영상 생성에 필요한 상세 데이터
    (JSON의 "encodingRequest" 내부 필드들과 매핑)
    """
    videoId: str                    
    videoTitle: str                 
    description: Optional[str] = "" # 설명 필드 추가 (안전하게 Optional)
    sequence: Optional[int] = 1     # 순서 필드 추가
    renderSettings: RenderSettings  
    audio: AudioWrapper             
    scenes: List[Scene]             
    metadata: Optional[dict] = None

    # ==============================================================================
# 📦 6. 최상위 작업 페이로드 (VideoJobPayload) - [이게 빠져서 에러 발생]
# ==============================================================================

class VideoJobPayload(BaseModel):
    """
    [Root DTO] RabbitMQ에서 수신한 메시지 전체 구조
    Java가 보낸 JSON의 최상위 루트입니다.
    """
    jobType: str
    encodingRequest: EncodingRequest
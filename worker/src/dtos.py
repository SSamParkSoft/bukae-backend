from pydantic import BaseModel, field_validator, ValidationInfo, Field, AliasChoices
from typing import Literal

# ==============================================================================
# 📌 1. 공통 데이터 모델 (Common)
#    - 좌표, 크기, 변환 정보 등 여러 곳에서 재사용되는 구조
# ==============================================================================

class Anchor(BaseModel):
    """
    [요소 기준점 (Anchor Point)]
    객체의 회전이나 크기 조절 시 기준이 되는 중심점 좌표입니다.
    
    * 값 범위: 0.0 ~ 1.0 (상대 좌표)
    * 활용: 
      - (0.5, 0.5): 정중앙 (회전 시 제자리 회전)
      - (0.0, 0.0): 좌상단 (일반적인 2D 그래픽 좌표계)
    """
    x: float
    y: float

class Transform(BaseModel):
    """
    [객체 변환 정보 (Transform Matrix)]
    프론트엔드(Canvas/Fabric.js) 상에서의 객체 상태를 그대로 전달받습니다.
    FFmpeg 필터 체인을 구성할 때 이 정보를 기반으로 좌표와 크기를 계산합니다.
    """
    x: float                # 캔버스 절대 X 좌표 (Pixel)
    y: float                # 캔버스 절대 Y 좌표 (Pixel)
    width: float            # 원본 소스의 너비
    height: float           # 원본 소스의 높이
    scaleX: float = 1.0     # 가로 스케일링 팩터
    scaleY: float = 1.0     # 세로 스케일링 팩터
    rotation: float = 0.0   # 회전 각도 (Radian)
    anchor: Anchor          # 기준점 정보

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
    codec: str | None = "h264"
    bitrate: str | None = "8M"
    
    backgroundColor: str = "#000000" # 기본 배경색: 검정

    # [검증 1] 기본값 보정 (Fallback)
    # Java 백엔드에서 null을 보내더라도 안전하게 기본값을 할당하여 인코딩 실패를 방지합니다.
    @field_validator('codec', 'bitrate', mode='before')
    @classmethod
    def set_default_if_none(cls, v: str | None, info: ValidationInfo) -> str:
        if v is None:
            if info.field_name == 'codec':
                return "h264" # 호환성이 가장 좋은 H.264 강제
            if info.field_name == 'bitrate':
                return "8M"   # FHD 기준 적정 비트레이트
        return v

    # [검증 2] 재생 속도 유효성 체크
    # FFmpeg의 setpts 필터는 0.0 이하의 값을 허용하지 않으므로, 잘못된 입력 시 1.0(정배속)으로 보정합니다.
    @field_validator('playbackSpeed', mode='before')
    @classmethod
    def validate_speed(cls, v):
        if v is None:
            return 1.0
        try:
            # 실수 연산 오차 등을 고려해 0.001 이하를 0으로 간주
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
    type: Literal['fade', 'slide', 'zoom', 'wipe', 'rotate', 'circle', 'none'] = 'fade'
    duration: float = 0.5
    
    # slide/wipe용 방향 (left, right, up, down)
    direction: str | None = None
    # zoom용 확대 배율
    # zoom용 확대 배율
    scale: float | None = None
    # rotate용 각도
    angle: int | None = None
    # [New] Easing Function (linear, easeIn, easeOut ...)
    easing: str | None = None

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

class TextDecoration(BaseModel):
    """텍스트 장식 (밑줄, 기울임)"""
    underline: bool = False
    italic: bool = False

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
    decoration: TextDecoration | None = None # [New]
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

class VideoLayer(BaseModel):
    """
    [New] 비디오 레이어 정보 (User Upload)
    """
    url: str
    fit: Literal['cover', 'contain', 'fill'] = 'cover'
    loop: bool = True
    mute: bool = True # 기본 Mute (TTS 집중)
    
    # [Trimming]
    trimStart: float = 0.0
    trimEnd: float | None = None

    transform: Transform

# ==============================================================================
# 🔊 3. 오디오 및 효과 (Audio & Effects)
# ==============================================================================

class BgmSettings(BaseModel):
    """배경음악(BGM) 설정"""
    enabled: bool = False
    # [Fix] AliasChoices를 사용하여 'url'과 'bgmUrl' 둘 다 허용하도록 수정
    url: str | None = Field(default=None, validation_alias=AliasChoices('url', 'bgmUrl')) 
    templateId: str | int | None = None # [Fix] Backend sends "bgm-1", so allow str
    volume: float = 0.3       # 볼륨 (0.0 ~ 1.0)
    fadeIn: float = 0.0       # 페이드인 시간 (초)
    fadeOut: float = 0.0      # 페이드아웃 시간 (초)

class VoiceSettings(BaseModel):
    """전역 음성(TTS) 설정"""
    enabled: bool = False
    templateId: str | None = None # [New] JSON String or ID
    volume: float = 1.0

class AudioWrapper(BaseModel):
    """오디오 설정 묶음 (BGM + Voice)"""
    bgm: BgmSettings
    voice: VoiceSettings

class SceneVoice(BaseModel):
    """개별 씬의 나레이션(TTS) 정보"""
    enabled: bool = False
    text: str | None = None # 읽을 텍스트
    # [Robustness] Java 측 필드명(voiceUrl/ttsUrl) 불일치 대비
    url: str | None = Field(default=None, validation_alias=AliasChoices('url', 'voiceUrl', 'ttsUrl'))
    startTime: float = 0.0

class SoundEffect(BaseModel):
    """
    [효과음 설정]
    - 특정 씬에서 재생될 짧은 오디오 (팝, 휘파람 등)
    """
    enabled: bool = False
    filename: str | None = None
    url: str | None = None
    startTime: float = 0.0
    volume: float = 1.0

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
    image: ImageLayer | None = None       # 메인 이미지 (Optional)
    video: VideoLayer | None = None       # 메인 비디오 (Optional)
    text: TextOverlay | None = None # 자막 (없을 수 있음)
    voice: SceneVoice | None = None # 나레이션 (없을 수 있음)
    soundEffect: SoundEffect | None = None # 효과음 (없을 수 있음)
    effects: dict | None = None     # 기타 특수효과 (파티클 등)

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
    description: str | None = "" # 설명 필드 추가 (안전하게 Optional)
    sequence: int | None = 1     # 순서 필드 추가
    renderSettings: RenderSettings  
    audio: AudioWrapper             
    scenes: list[Scene]             
    metadata: dict | None = None

    # ==============================================================================
# 📦 6. 최상위 작업 페이로드 (VideoJobPayload)
# ==============================================================================

class VideoJobPayload(BaseModel):
    """
    [Root DTO] RabbitMQ에서 수신한 메시지 전체 구조
    Java가 보낸 JSON의 최상위 루트입니다.
    """
    jobType: str
    encodingRequest: EncodingRequest
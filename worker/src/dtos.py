from pydantic import BaseModel, field_validator, ValidationInfo, Field, AliasChoices
from typing import Literal

# ==============================================================================
# 📌 1. 공통 데이터 모델 (Common)
#    - 좌표, 크기, 변환 정보 등 여러 곳에서 재사용되는 구조
# ==============================================================================

class Anchor(BaseModel):
    """
    요소 기준점 (Anchor Point)
    객체의 회전이나 크기 조절 시 기준이 되는 중심점 좌표 (0.0 ~ 1.0 상대 좌표)
    """
    x: float
    y: float

class Transform(BaseModel):
    """
    객체 변환 정보 (Transform Matrix)
    프론트엔드(Canvas)의 객체 상태를 전달받아 FFmpeg 필터 좌표 계산에 사용합니다.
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
    렌더링 설정
    해상도, FPS, 코덱 등 영상의 기술적 속성을 정의합니다.
    """
    resolution: Resolution
    fps: int = 30
    playbackSpeed: float = 1.0
    outputFormat: str = "mp4"
    
    # Java에서 null 수신 가능하므로 Optional 선언
    codec: str | None = "h264"
    bitrate: str | None = "8M"
    
    backgroundColor: str = "#000000" # 기본 배경색: 검정

    # 기본값 보정 (Fallback)
    # 백엔드에서 null이 오더라도 안전한 기본값 할당
    @field_validator('codec', 'bitrate', mode='before')
    @classmethod
    def set_default_if_none(cls, v: str | None, info: ValidationInfo) -> str:
        if v is None:
            if info.field_name == 'codec':
                return "h264" # 호환성이 가장 좋은 H.264 강제
            if info.field_name == 'bitrate':
                return "8M"   # FHD 기준 적정 비트레이트
        return v

    # 재생 속도 유효성 체크
    # FFmpeg setpts 필터 오류 방지를 위해 0.001 이하는 1.0으로 보정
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

    @field_validator('fps', mode='before')
    @classmethod
    def validate_fps(cls, v):
        if v is None:
            return 30
        try:
            fps = int(v)
            if fps <= 0:
                return 30
            return fps
        except (ValueError, TypeError):
            return 30

class Transition(BaseModel):
    """
    씬 전환 효과 설정
    """
    type: Literal[
        'fade', 'slide', 'zoom', 'wipe', 'rotate', 'circle', 'glitch', 'pixelize', 'none',
        'dissolve', 'cover', 'reveal', 'blur', 'hblur', 'zoomin', 'rectcrop', 'circlecrop', 'diag' 
    ] = 'none'
    duration: float = 0.5
    
    # slide/wipe용 방향 (left, right, up, down)
    direction: str | None = None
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

class Motion(BaseModel):
    """
    이미지/비디오 모션 효과 설정 (Pan, Zoom, Rotate 등)
    """
    type: Literal['pan', 'zoom', 'rotate', 'static'] = 'static'
    duration: float = 5.0
    start: float = 0.0
    params: dict = {} # 상세 파라미터 (direction, scaleFrom, etc.)
    easing: Literal['linear', 'easeIn', 'easeOut', 'easeInOut'] = 'easeInOut'

class ImageLayer(BaseModel):
    """
    이미지 레이어 정보
    - url: S3/Unsplash 등의 이미지 주소
    - fit: 화면 맞춤 방식 (cover: 꽉 채우기, contain: 다 보여주기)
    """
    url: str
    fit: Literal['cover', 'contain', 'fill'] = 'contain'
    transform: Transform
    motion: Motion | None = None # [New] 모션 효과

class VideoLayer(BaseModel):
    """
    비디오 레이어 정보 (User Upload)
    """
    url: str
    fit: Literal['cover', 'contain', 'fill'] = 'cover'
    loop: bool = True
    mute: bool = True # 기본 Mute (TTS 집중)
    
    # [Trimming]
    trimStart: float = 0.0
    trimEnd: float | None = None

    transform: Transform
    motion: Motion | None = None # [New] 모션 효과

# ==============================================================================
# 🔊 3. 오디오 및 효과 (Audio & Effects)
# ==============================================================================

class BgmSettings(BaseModel):
    """배경음악(BGM) 설정"""
    enabled: bool = False
    # 'url'과 'bgmUrl' 별칭 허용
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
    # 필드명 불일치 호환성 보장 (voiceUrl/ttsUrl)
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

# ==============================================================================
# 📦 5. 최상위 요청 객체 (ROOT Payload)
# ==============================================================================

class EncodingRequest(BaseModel):
    """
    영상 생성 요청 데이터 (JSON 'encodingRequest' 하위)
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
    RabbitMQ 수신 메시지 최상위 구조 (Root DTO)
    """
    jobType: str
    encodingRequest: EncodingRequest

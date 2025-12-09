from pydantic import BaseModel, field_validator, ValidationInfo
from typing import List, Optional, Literal

# --- Common ---
class Anchor(BaseModel):
    x: float
    y: float

class Transform(BaseModel):
    x: float
    y: float
    width: float
    height: float
    scaleX: float = 1.0
    scaleY: float = 1.0
    rotation: float = 0.0  # Radian input
    anchor: Anchor

# --- Components ---
class Resolution(BaseModel):
    width: int
    height: int

class RenderSettings(BaseModel):
    resolution: Resolution
    fps: int = 30
    playbackSpeed: float = 1.0
    outputFormat: str = "mp4"
    
    # [수정] Java에서 null을 보낼 수 있으므로 Optional로 선언
    codec: Optional[str] = "h264"
    bitrate: Optional[str] = "8M"
    
    backgroundColor: str = "#000000"

    # [검증 1] 코덱/비트레이트가 null(None)이면 기본값 할당
    @field_validator('codec', 'bitrate', mode='before')
    @classmethod
    def set_defaults(cls, v: Optional[str], info: ValidationInfo) -> str:
        if v is None:
            if info.field_name == 'codec':
                return "h264"
            if info.field_name == 'bitrate':
                return "8M"
        return v

    # [검증 2] 재생 속도가 0.0이거나 null이면 1.0으로 안전하게 보정 (FFmpeg 에러 방지)
    @field_validator('playbackSpeed', mode='before')
    @classmethod
    def validate_speed(cls, v):
        if v is None:
            return 1.0
        try:
            # 0.0 이거나 음수면 1.0으로 강제
            if float(v) <= 0.001:
                return 1.0
        except (ValueError, TypeError):
            return 1.0
        return v

class Transition(BaseModel):
    type: Literal['fade', 'slide', 'zoom', 'wipe', 'rotate', 'none'] = 'fade'
    duration: float = 0.5
    
    # Java에서 해당 타입이 아닐 때 null을 보내므로 Optional 처리
    direction: Optional[str] = None
    scale: Optional[float] = None
    angle: Optional[int] = None

class FontStyle(BaseModel):
    family: str = "Arial"
    size: int = 48
    weight: str = "normal"
    style: str = "normal"

class Stroke(BaseModel):
    enabled: bool = False
    color: str = "#000000"
    width: int = 0

class Shadow(BaseModel):
    enabled: bool = False
    color: str = "#000000"
    blur: int = 0
    offsetX: int = 0
    offsetY: int = 0

class TextOverlay(BaseModel):
    content: str
    visible: bool = True
    font: FontStyle
    color: str = "#ffffff"
    stroke: Stroke
    shadow: Shadow
    alignment: str = "center"
    transform: Transform

class ImageLayer(BaseModel):
    url: str
    fit: Literal['cover', 'contain', 'fill'] = 'contain'
    transform: Transform

# --- Audio & Effects ---
class BgmSettings(BaseModel):
    enabled: bool = False
    url: Optional[str] = None
    volume: float = 0.3
    fadeIn: float = 0.0
    fadeOut: float = 0.0

class VoiceSettings(BaseModel):
    enabled: bool = False
    volume: float = 1.0

class AudioWrapper(BaseModel):
    bgm: BgmSettings
    voice: VoiceSettings

class SceneVoice(BaseModel):
    enabled: bool = False
    text: Optional[str] = None
    url: Optional[str] = None

class Scene(BaseModel):
    sceneId: int
    order: int
    duration: float
    transition: Transition
    image: ImageLayer
    text: Optional[TextOverlay] = None
    voice: Optional[SceneVoice] = None
    effects: Optional[dict] = None

# --- ROOT ---
class VideoRequest(BaseModel):
    videoId: str
    videoTitle: str
    renderSettings: RenderSettings
    audio: AudioWrapper
    scenes: List[Scene]
    metadata: Optional[dict] = None
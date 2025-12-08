from pydantic import BaseModel, Field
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
    codec: str = "h264"
    bitrate: str = "8M"
    backgroundColor: str = "#000000"

class Transition(BaseModel):
    type: Literal['fade', 'slide', 'zoom', 'wipe', 'rotate', 'none'] = 'fade'
    duration: float = 0.5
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
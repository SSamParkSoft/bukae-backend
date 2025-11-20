# 숏폼 비디오 상수
SHORTS_W = 1080
SHORTS_H = 1920
MAX_DURATION = 60.0  # 초
EPS = 0.05  # 시간 계산 시 정확한 끝점을 피하기 위한 작은 안전 마진

# --- Layout ---
SUBTITLE_AREA_HEIGHT = 350
CONTENT_AREA_H = SHORTS_H - SUBTITLE_AREA_HEIGHT
CONTENT_AREA_W = SHORTS_W
FONT_PATH = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf"

# --- Effects ---
ZOOM_RATIO = 1.10

# --- Style Templates ---
SUBTITLE_STYLE = {
    "fontsize": 60,
    "color": "white",
    "font": FONT_PATH,
    "stroke_color": "black",
    "stroke_width": 3,
    "method": "caption",
    "align": "center",
}

WATERMARK_STYLE = {
    "opacity": 0.6,
    "margin": 30
}

# --- Encoding ---
VIDEO_ENCODING_PARAMS = {
    "codec": "libx264",
    "audio_codec": "aac",
    "fps": 24,
    "preset": "medium",
    "threads": 4,
}

# --- AI Task Defaults ---
DEFAULT_TTS_SPEED = 1.5

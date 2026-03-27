import math
from src.logger import get_logger

# 로거 설정 (JSON 포맷터 적용을 위해 get_logger 사용)
logger = get_logger(__name__)

def hex_to_ffmpeg_color(hex_color: str) -> str:
    """
    Hex Color Code를 FFmpeg 형식으로 변환합니다.
    예: #FFFFFF -> 0xFFFFFF
    """
    if not hex_color:
        return "0xFFFFFF"  # 기본값: 흰색
    
    # 입력값이 이미 0x로 시작하는 경우 방어
    if hex_color.startswith("0x"):
        return hex_color
        
    return hex_color.replace("#", "0x")

def rad_to_deg(radian: float) -> float:
    """Radian 값을 Degree(도)로 변환합니다."""
    try:
        return math.degrees(radian)
    except Exception as e:
        logger.warning(f"⚠️ [Transform] Radian 변환 실패 ({radian}): {e}")
        return 0.0

def calculate_bbox_position(transform: dict, fallback_width: float = 1080.0, fallback_height: float = 0.0) -> tuple:
    """
    좌표 변환 로직
    프론트엔드(Fabric.js)의 Center-Based 좌표계를 FFmpeg(drawtext/overlay)의 Top-Left 좌표계로 변환합니다.
    공식: TargetX = CenterX - (Width * ScaleX * AnchorX)
    """
    try:
        # 1. 기본값 추출 (방어 코드)
        x = float(transform.get('x', 0))
        y = float(transform.get('y', 0))
        w = float(transform.get('width', 0))
        h = float(transform.get('height', 0))
        
        sx = float(transform.get('scaleX', 1.0))
        sy = float(transform.get('scaleY', 1.0))
        
        # Anchor 추출 (없으면 Top-Left 0,0 가정)
        anchor = transform.get('anchor', {'x': 0, 'y': 0})
        # Anchor가 dict가 아닐 경우 대비 (Pydantic 모델인 경우 등)
        if hasattr(anchor, 'x'): 
            ax = anchor.x
            ay = anchor.y
        elif isinstance(anchor, dict):
            ax = float(anchor.get('x', 0))
            ay = float(anchor.get('y', 0))
        else:
            ax, ay = 0.0, 0.0
        
        # [BugFix] width/height가 0으로 들어오는 경우 (프론트엔드 버그 등) 방어
        # 0이면 Anchor 계산이 무화되어 정가운데(x,y)가 좌상단이 되어버림 -> 우하단으로 치우침
        # 따라서 0일 경우 현재 캔버스 크기 기준으로 Fallback하여 좌표를 보정함
        calc_w = w if w > 0 else float(fallback_width)
        calc_h = h if h > 0 else float(fallback_height)

        # 2. 좌표 변환 계산
        # FFmpeg는 좌상단(Top-Left)이 (0,0) 기준이므로,
        # 요소의 중심점(x, y)에서 너비/높이의 Anchor 비율만큼 빼줘야 좌상단 좌표가 나옴
        final_x = x - (calc_w * sx * ax)
        final_y = y - (calc_h * sy * ay)
        
        # [Debug] 좌표 변환 로그 (필요시 활성화)
        # logger.debug(f"📐 Coord Trans: ({x},{y}) -> ({final_x},{final_y}) | Anchor:({ax},{ay})")
        
        # 소수점 버림 (FFmpeg 픽셀 좌표는 정수)
        return int(final_x), int(final_y)

    except Exception as e:
        logger.error(f"❌ [Transform] 좌표 변환 중 오류 발생: {transform} -> {e}")
        return 0, 0  # 안전하게 0,0 반환

import math

def hex_to_ffmpeg_color(hex_color: str) -> str:
    """
    #FFFFFF -> 0xFFFFFF 형태로 변환 (FFmpeg 옵션용)
    입력이 없거나 None이면 흰색(0xFFFFFF) 반환
    """
    if not hex_color:
        return "0xFFFFFF"
    return hex_color.replace("#", "0x")

def rad_to_deg(radian: float) -> float:
    """Radian 값을 Degree로 변환"""
    return math.degrees(radian)

def calculate_bbox_position(transform: dict) -> tuple:
    """
    [핵심 로직]
    프론트엔드(Fabric.js)의 Transform 정보를 받아 
    FFmpeg가 이해하는 Top-Left 기준 (x, y) 좌표로 변환합니다.
    
    공식: TargetX = CenterX - (Width * ScaleX * AnchorX)
    """
    # 기본값 방어 코드
    x = transform.get('x', 0)
    y = transform.get('y', 0)
    w = transform.get('width', 0)
    h = transform.get('height', 0)
    
    sx = transform.get('scaleX', 1.0)
    sy = transform.get('scaleY', 1.0)
    
    # Anchor가 없는 경우 (이미지 등) 0,0(Top-Left)으로 가정
    anchor = transform.get('anchor', {'x': 0, 'y': 0})
    ax = anchor.get('x', 0)
    ay = anchor.get('y', 0)
    
    # 앵커 포인트 보정 계산
    final_x = x - (w * sx * ax)
    final_y = y - (h * sy * ay)
    
    # 소수점은 버리고 정수로 반환 (FFmpeg 픽셀 좌표)
    return int(final_x), int(final_y)
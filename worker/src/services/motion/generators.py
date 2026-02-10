import ffmpeg
from ...dtos import Motion

class MotionGenerators:
    """
    FFmpeg Motion Effect Generators
    - Pan/Zoom: uses 'zoompan' filter
    - Rotate: uses 'rotate' filter
    """

    @staticmethod
    def apply_zoom_pan(stream, motion: Motion, fps: float = 30.0):
        """
        Zoom/Pan 효과 적용 (zoompan 필터 사용)
        """
        duration = motion.duration
        # zoompan은 프레임 단위로 duration을 설정해야 함
        frames = int(duration * fps)
        
        # 기본값
        z_expr = "1.0"
        x_expr = "iw/2-(iw/zoom/2)" # Center X
        y_expr = "ih/2-(ih/zoom/2)" # Center Y
        s_size = "1920x1080" # Default resolution (Should be passed or handled contextually, but zoompan keeps input SAR usually if strictly set?) 
        # Actually zoompan resets resolution to 1280x720 by default unless 's' is specified.
        # We should use input size or target size.
        # For now, let's assume we want to keep input size or target specific HD.
        # Ideally this should be flexible. 
        # Let's set 's' to '1920x1080' for now as standard FHD, or receive it.
        # If we don't set 's', it defaults to 1280x720 which is bad.
        
        # Parsing Params
        params = motion.params or {}
        
        # 1. ZOOM Logic
        if motion.type == 'zoom':
            # scaleFrom -> scaleTo
            start_zoom = params.get('scaleFrom', 1.0)
            end_zoom = params.get('scaleTo', 1.5)
            
            # Easing Logic (Linear for FFmpeg expression simplicity for now, or use 'on' based interpolation)
            # zoom = start + (end-start) * (on/frames)
            # on: current frame index
            steps = "on"
            
            if start_zoom == end_zoom:
                z_expr = f"{start_zoom}"
            else:
                # zoom expression
                # Note: zoompan zooms into the center by default if x,y are centered.
                z_expr = f"{start_zoom}+({end_zoom}-{start_zoom})*({steps}/{frames})"
                
        # 2. PAN Logic
        elif motion.type == 'pan':
            # Pan은 보통 줌 상태에서 이동하거나, Fit Cover 상태에서 이동.
            # 여기서는 Zoom 1.0 이상인 상태에서 Viewport를 이동하는 것으로 구현.
            # direction: 'left', 'right', 'up', 'down'
            direction = params.get('direction', 'right')
            start_zoom = params.get('scaleFrom', 1.2) # Pan을 위해서는 약간 확대가 필요 (여백 방지)
            end_zoom = params.get('scaleTo', 1.2)
            
            z_expr = f"{start_zoom}"
            
            # x, y calculation based on direction
            # Center: iw/2 - iw/zoom/2
            # Left edge: 0
            # Right edge: iw - iw/zoom
            
            if direction == 'left': # Move Left (View moves Right to Left? No, Camera moves Right -> Image moves Left)
                # "Pan Left": Camera pans left.
                # Start: Center/Right -> End: Left?
                # Usually "Pan Left" means showing right side then moving to left side.
                # x: (iw-iw/zoom) -> 0
                x_expr = f"(iw-iw/zoom)*(1-on/{frames})"
                
            elif direction == 'right': # Camera pans right
                # Start: 0 -> End: (iw-iw/zoom)
                x_expr = f"(iw-iw/zoom)*(on/{frames})"
                
            elif direction == 'up': # Camera pans up (Image moves down)
                # y: (ih-ih/zoom) -> 0
                y_expr = f"(ih-ih/zoom)*(1-on/{frames})"
                
            elif direction == 'down': # Camera pans down
                # y: 0 -> (ih-ih/zoom)
                y_expr = f"(ih-ih/zoom)*(on/{frames})"

        # Apply Filter
        # s='1920x1080' (Hardcoded for prototype safety, should be dynamic in production)
        # d=frames
        # fps=fps
        return stream.filter(
            'zoompan', 
            z=z_expr, 
            x=x_expr, 
            y=y_expr, 
            d=frames, 
            s='1920x1080',
            fps=fps
        )

    @staticmethod
    def apply_rotate(stream, motion: Motion):
        """
        회전 효과 적용 (rotate 필터)
        """
        duration = motion.duration
        params = motion.params or {}
        
        start_angle = params.get('rotationFrom', 0)
        end_angle = params.get('rotationTo', 360)
        
        # angle arithmetic in radians
        # FFmpeg rotate uses radians usually, or degrees via simple math?
        # rotate filter 'angle' is in radians by default. PI is available.
        # But user input might be degrees. Let's assume Degrees and convert.
        
        # deg2rad helper in expression? 
        # angle = (start + (end-start)*t/duration) * PI / 180
        
        angle_expr = f"({start_angle}+({end_angle}-{start_angle})*t/{duration})*PI/180"
        
        # c='none' keeps transparency if image has alpha
        return stream.filter('rotate', angle=angle_expr, c='none', ow='iw', oh='ih')

    @staticmethod
    def apply_static(stream):
        """
        정적 (No Motion) - 아무 효과 없음 (Pass-through)
        단, 규격 통일을 위해 scale 등은 외부에서 처리됨.
        """
        return stream

from .generators import MotionGenerators
from ...dtos import Motion

class MotionManager:
    """
    모션 효과 관리자
    - MotionConfig를 해석하여 적절한 FFmpeg Generator를 호출
    """
    def __init__(self):
        self.generators = MotionGenerators()

    def apply_motion(self, stream, motion: Motion, fps: float = 30.0):
        """
        모션 효과 적용 진입점
        """
        if not motion or motion.type == 'static':
            return self.generators.apply_static(stream)
            
        if motion.type in ['zoom', 'pan']:
            return self.generators.apply_zoom_pan(stream, motion, fps)
            
        if motion.type == 'rotate':
            return self.generators.apply_rotate(stream, motion)
            
        # Fallback
        return stream

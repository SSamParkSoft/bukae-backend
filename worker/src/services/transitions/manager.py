
from .generators import TransitionGenerators

class TransitionManager:
    """
    트랜지션 효과를 관리하고 FFmpeg 필터 체인을 생성하는 매니저.
    Composer에서 호출하여 사용.
    """
    
    def __init__(self):
        self.generators = TransitionGenerators()

    def apply_custom_transition(self, stream_a, stream_b, trans_obj, duration, offset):
        """
        두 ffmpeg 스트림 객체(Node)를 입력받아,
        Manual Transition이 적용된 새로운 스트림 객체를 반환.
        
        Returns:
            ffmpeg.nodes.FilterableStream (합성된 스트림)
            또는 None (Manual Transition 대상이 아닌 경우)
        """
        t_type = (trans_obj.type or 'none').lower()
        
        if t_type == 'rotate':
            return self.generators.apply_rotate(stream_a, stream_b, duration, offset)
        
        elif t_type == 'glitch':
            return self.generators.apply_glitch(stream_a, stream_b, duration, offset)
            
        elif t_type == 'blur':
            return self.generators.apply_blur(stream_a, stream_b, duration, offset)
            
        elif t_type == 'zoom':
            # Zoom Out (scale < 1.0)만 Manual로 처리
            scale = getattr(trans_obj, 'scale', 1.2)
            if scale is not None and float(scale) < 1.0:
                return self.generators.apply_zoom_out(stream_a, stream_b, duration, offset)
            else:
                return None # xfade 사용
        
        return None

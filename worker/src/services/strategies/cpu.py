import ffmpeg
from .base import FFmpegStrategy

class CpuStrategy(FFmpegStrategy):
    """
    [Legacy] CPU 기반 FFmpeg 전략
    안정성을 최우선으로 하며 libx264와 소프트웨어 필터를 사용합니다.
    """

    def create_input(self, path: str, **kwargs):
        # 기본 입력 (별도 가속 옵션 없음)
        return ffmpeg.input(path, **kwargs)

    def apply_scale(self, stream, width: int, height: int, mode: str = 'contain'):
        """
        Standard 'scale', 'crop', 'pad' logic
        """
        if mode == 'cover':
            # 1. Scale with 'increase' (꽉 채우기)
            stream = stream.filter('scale', w=width, h=height, force_original_aspect_ratio='increase')
            # 2. Crop Center (Sub-pixel 오차 방지를 위한 식)
            crop_w = f"min(iw,{width})"
            crop_h = f"min(ih,{height})"
            crop_x = f"(iw-{crop_w})/2"
            crop_y = f"(ih-{crop_h})/2"
            stream = stream.filter('crop', w=crop_w, h=crop_h, x=crop_x, y=crop_y)
        
        elif mode == 'contain':
            # 1. Scale with 'decrease' (안에 맞추기)
            stream = stream.filter('scale', w=width, h=height, force_original_aspect_ratio='decrease')
            # 2. Pad (Black bars)
            stream = stream.filter('pad', width, height, '(ow-iw)/2', '(oh-ih)/2', color='black')
        
        else:
            # Force Resize (Stretch)
            stream = stream.filter('scale', w=width, h=height)

        return stream

    def get_encoding_args(self, fps: int = 30) -> dict:
        return {
            'c:v': 'libx264',
            'preset': 'superfast',
            'crf': '23',
            'threads': '1',
            'c:a': 'aac'
        }

    def get_pixel_format(self) -> str:
        return 'yuv420p'

    def get_final_output_args(self) -> dict:
        return {
            'vcodec': 'libx264',
            'acodec': 'aac',
            'audio_bitrate': '192k',
            'ar': '44100',
            'pix_fmt': 'yuv420p',
            'preset': 'medium',      # 최종본은 superfast보다 화질 중시
            'crf': '23',
            'threads': '1',
            'max_muxing_queue_size': '512'
        }

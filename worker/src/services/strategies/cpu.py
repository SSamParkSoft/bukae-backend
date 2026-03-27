import ffmpeg
from .base import FFmpegStrategy
from src.exceptions import InvalidPayloadError
from src.utils.transform import hex_to_ffmpeg_color

class CpuStrategy(FFmpegStrategy):
    """
    [Legacy] CPU 기반 FFmpeg 전략
    안정성을 최우선으로 하며 libx264와 소프트웨어 필터를 사용합니다.
    """

    def create_input(self, path: str, **kwargs):
        # 기본 입력 (별도 가속 옵션 없음)
        return ffmpeg.input(path, **kwargs)

    def apply_scale(self, stream, width: int, height: int, mode: str = 'contain', pad_color: str = 'black'):
        """
        Standard 'scale', 'crop', 'pad' logic
        """
        pad_color_value = hex_to_ffmpeg_color(pad_color) if isinstance(pad_color, str) and pad_color.startswith("#") else pad_color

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
            stream = stream.filter('pad', width, height, '(ow-iw)/2', '(oh-ih)/2', color=pad_color_value)
        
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

    def _resolve_final_codec(self, codec: str | None) -> str:
        normalized = (codec or 'h264').strip().lower()
        codec_map = {
            'h264': 'libx264',
            'avc': 'libx264',
            'libx264': 'libx264',
            'h265': 'libx265',
            'hevc': 'libx265',
            'libx265': 'libx265',
        }

        if normalized not in codec_map:
            raise InvalidPayloadError(
                f"지원하지 않는 비디오 코덱입니다: {codec}",
                details={"codec": codec},
            )

        return codec_map[normalized]

    def get_final_output_args(self, codec: str | None = None, bitrate: str | None = None) -> dict:
        vcodec = self._resolve_final_codec(codec)
        args = {
            'vcodec': vcodec,
            'acodec': 'aac',
            'audio_bitrate': '192k',
            'ar': '44100',
            'pix_fmt': 'yuv420p',
            'preset': 'medium',      # 최종본은 superfast보다 화질 중시
            'threads': '1',
            'max_muxing_queue_size': '512'
        }

        if vcodec == 'libx265':
            args['tag:v'] = 'hvc1'

        if bitrate:
            args['video_bitrate'] = bitrate
        else:
            args['crf'] = '23'

        return args

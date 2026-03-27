import ffmpeg
from src.config import config
from .base import FFmpegStrategy
from .cpu import CpuStrategy
from src.exceptions import InvalidPayloadError

class GpuStrategy(CpuStrategy):
    """
    [Optimized] NVIDIA GPU 기반 FFmpeg 전략
    CPU 전략을 상속받아 필터 로직(Scaling/Padding)은 재사용하고,
    입출력(Decode/Encode) 단계에서 하드웨어 가속을 처리합니다.
    """
    
    def __init__(self, gpu_id: int):
        self.gpu_id = gpu_id
        self.preset = config.GPU_PRESET
        self.cq = config.NVENC_CQ_TARGET

    def create_input(self, path: str, **kwargs):
        # [Decoding Optimization]
        # hwaccel='cuda': 디코딩을 GPU에서 수행
        # hwaccel_output_format='cuda': 디코딩된 프레임을 GPU VRAM에 유지
        # 하지만 SW Filter(Scale/Crop)를 쓰기 위해선 CPU로 내려야 하므로
        # 여기서는 hwaccel_output_format을 지정하지 않거나, 명시적으로 다운로드해야 함.
        # ffmpeg-python에서 hwaccel='cuda'만 쓰면 보통 SW 포맷으로 자동 변환해주기도 하지만,
        # 명시적인 제어를 위해 VideoEngine에서 처리하도록 함.
        
        # [Strategy Change]
        # input에서 'cuda' 포맷으로 내보내면 뒤에 붙는 'scale'(sw) 필터가 에러남.
        # 따라서 여기서는 디코딩만 가속하고 바로 RAM으로 내리는 설정을 사용.
        # hwaccel='cuda' (Decoder uses GPU)
        # (Implicit memory transfer to system memory for next filters if output_format not set)
        return ffmpeg.input(path, hwaccel='cuda', **kwargs)

    def get_encoding_args(self, fps: int = 30) -> dict:
        return {
            'c:v': 'hevc_nvenc',
            'tag:v': 'hvc1',
            'profile:v': 'main',
            'level:v': '5.1',
            'preset': self.preset,
            'cq': str(self.cq),
            'qmin': str(self.cq - 4),
            'qmax': str(self.cq + 4),
            'b:v': '0',
            'maxrate:v': '12M',
            'bufsize:v': '24M',
            'rc-lookahead': '16',
            'spatial-aq': '1',
            'temporal-aq': '1',
            'bf': '3',
            'c:a': 'aac',
            'b:a': '128k'
        }
    
    # apply_scale은 CpuStrategy(부모)의 로직을 그대로 사용 (SW Scale)
    # create_input에서 hwaccel='cuda'를 썼으므로 디코딩 부하만 감소.

    def _resolve_final_codec(self, codec: str | None) -> tuple[str, str]:
        normalized = (codec or 'h264').strip().lower()
        codec_map = {
            'h264': ('h264_nvenc', 'high'),
            'avc': ('h264_nvenc', 'high'),
            'libx264': ('h264_nvenc', 'high'),
            'h265': ('hevc_nvenc', 'main'),
            'hevc': ('hevc_nvenc', 'main'),
            'libx265': ('hevc_nvenc', 'main'),
        }

        if normalized not in codec_map:
            raise InvalidPayloadError(
                f"지원하지 않는 비디오 코덱입니다: {codec}",
                details={"codec": codec},
            )

        return codec_map[normalized]

    def get_final_output_args(self, codec: str | None = None, bitrate: str | None = None) -> dict:
        vcodec, profile = self._resolve_final_codec(codec)
        args = {
            'vcodec': vcodec,
            'acodec': 'aac',
            'audio_bitrate': '192k',
            'ar': '44100',
            'pix_fmt': 'yuv420p',
            
            # [NVENC Optimized Setting]
            'preset': 'p4',           # Balanced Performance
            'profile:v': profile,
            'level:v': '5.1' if vcodec == 'hevc_nvenc' else '4.1',
            'rc-lookahead': '16',
            'spatial-aq': '1',
            'temporal-aq': '1',
            'bf': '3',
            
            # Stability
            'max_muxing_queue_size': '1024'
        }

        if vcodec == 'hevc_nvenc':
            args['tag:v'] = 'hvc1'

        if bitrate:
            args['video_bitrate'] = bitrate
            args['maxrate:v'] = bitrate
            args['bufsize:v'] = bitrate
        else:
            args['cq'] = '25'
            args['qmin'] = '21'
            args['qmax'] = '29'
            args['b:v'] = '0'
            args['maxrate:v'] = '12M'
            args['bufsize:v'] = '24M'

        return args

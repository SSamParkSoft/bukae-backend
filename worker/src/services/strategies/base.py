from abc import ABC, abstractmethod
import ffmpeg

class FFmpegStrategy(ABC):
    """
    FFmpeg 명령어 구성 및 필터 생성을 위한 추상 전략 클래스
    """

    @abstractmethod
    def create_input(self, path: str, **kwargs):
        """입력 스트림 생성 (hwaccel 적용 여부 결정)"""
        pass

    @abstractmethod
    def apply_scale(self, stream, width: int, height: int, mode: str = 'contain', pad_color: str = 'black'):
        """
        해상도 조정 (Scale)
        mode: 'cover' | 'contain' | 'force'
        """
        pass

    @abstractmethod
    def get_encoding_args(self, fps: int = 30) -> dict:
        """인코딩 파라미터 반환 (C++ Map 스타일)"""
        pass
    
    @abstractmethod
    def get_pixel_format(self) -> str:
        """최종 픽셀 포맷 (yuv420p vs nv12 등)"""
        pass

    @abstractmethod
    def get_final_output_args(self, codec: str | None = None, bitrate: str | None = None) -> dict:
        """[Composer 용] 최종 병합영상 인코딩 파라미터 반환"""
        pass

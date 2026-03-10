import ffmpeg
from src.config import config
from src.logger import get_logger

class VisualRenderer:
    """
    [비디오/이미지 렌더링 서비스]
    VideoEngine에서 분리된 시각 요소 처리 전담 컴포넌트입니다.
    - 비디오: Trimming, Loop, HW Decoding(Strategy), Scaling
    - 이미지: Ken Burns 효과, Fit/Contain Scaling
    """

    def __init__(self, canvas_w: int = 1080, canvas_h: int = 1920, pix_fmt: str = 'yuv420p', target_fps: int = 30):
        self.logger = get_logger(__name__)
        self.canvas_w = canvas_w
        self.canvas_h = canvas_h
        self.pix_fmt = pix_fmt
        self.target_fps = target_fps

    def prepare_video(self, video_path: str, video_layer, duration: float, strategy):
        """
        [비디오 레이어 처리]
        Strategy를 통해 하드웨어 가속 디코딩을 수행하고, Trim/Loop/Scale 필터를 적용합니다.
        """
        trim_start = video_layer.trimStart
        trim_end = video_layer.trimEnd
        seek_buffer = 3.0 # 안전 마진
        
        if trim_start > seek_buffer:
            input_seek = trim_start - seek_buffer
            filter_start = seek_buffer
        else:
            input_seek = 0.0
            filter_start = trim_start

        # [1] Strategy: 하드웨어 디코딩 가능한 입력 스트림 생성
        stream = strategy.create_input(video_path, ss=input_seek)
        
        # [2] Trim 적용
        if trim_end:
            clip_dur = trim_end - trim_start
            stream = stream.trim(start=filter_start, duration=clip_dur)
        else:
            stream = stream.trim(start=filter_start)
            
        stream = stream.setpts('PTS-STARTPTS')
        
        # 3. Loop 적용 (ffmpeg-python loop 필터)
        if video_layer.loop:
            stream = stream.filter('loop', loop=-1, size=32767, start=0)
            
        # 4. Scale & Crop (Strategy 위임: HW Download + SW Filter)
        stream = strategy.apply_scale(stream, self.canvas_w, self.canvas_h, mode=video_layer.fit)

        # 5. 최종 길이 컷팅
        stream = stream.trim(duration=duration)
        
        return (
            stream
            .filter('setsar', 1)
            .filter('fps', fps=self.target_fps, round='up')
            .filter('format', self.pix_fmt)
        )

    def prepare_image(self, image_path: str, image_layer, duration: float, strategy):
        """
        [이미지 레이어 처리]
        이미지 파일을 입력받아 Ken Burns 효과 또는 단순 리사이징을 적용합니다.
        """
        # 이미지 입력 생성 (Loop=1)
        stream = ffmpeg.input(image_path, loop=1, t=duration)
        
        fit = getattr(image_layer, 'fit', 'cover')
        
        if fit == 'cover' and duration > 0:
            # Ken Burns 효과: 1.2배 확대 후 시간에 따라 Crop 이동
            w, h = self.canvas_w, self.canvas_h
            stream = (stream
                .filter('scale', w=f"{w}*1.2", h=f"{h}*1.2", force_original_aspect_ratio='increase')
                .filter('crop', w=w, h=h, 
                        x=f"(iw-{w})/2", 
                        y=f"(ih-{h})/2 + (t/{duration})*(ih-{h})*0.2")
            )
        else:
            # Contain/Cover 정적 리사이징 (Strategy 사용)
            stream = strategy.apply_scale(stream, self.canvas_w, self.canvas_h, mode='contain')
        
        return (
            stream
            .filter('setsar', 1)
            .filter('fps', fps=self.target_fps, round='up')
            .filter('format', strategy.get_pixel_format())
        )

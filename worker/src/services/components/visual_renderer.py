import ffmpeg
from src.logger import get_logger
from src.utils.transform import hex_to_ffmpeg_color

class VisualRenderer:
    """
    [비디오/이미지 렌더링 서비스]
    VideoEngine에서 분리된 시각 요소 처리 전담 컴포넌트입니다.
    - 비디오: Trimming, Loop, HW Decoding(Strategy), Scaling
    - 이미지: Ken Burns 효과, Fit/Contain Scaling
    """

    def __init__(self, canvas_w: int = 1080, canvas_h: int = 1920, pix_fmt: str = 'yuv420p', target_fps: int = 30, background_color: str = '#000000'):
        self.logger = get_logger(__name__)
        self.canvas_w = canvas_w
        self.canvas_h = canvas_h
        self.pix_fmt = pix_fmt
        self.target_fps = target_fps
        self.background_color = background_color or '#000000'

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
            # loop 필터 이후 타임스탬프를 재생성하지 않으면 source ffmpeg가 EOF를
            # 내지 못하고 파이프 전송이 장시간 매달릴 수 있습니다.
            stream = stream.setpts(f'N/{self.target_fps}/TB')
            
        layer_w, layer_h, pos_x, pos_y = self._resolve_layer_bounds(getattr(video_layer, 'transform', None))

        # 4. Scale & Place (회전/모션은 여기서 다루지 않음)
        stream = strategy.apply_scale(
            stream,
            layer_w,
            layer_h,
            mode=getattr(video_layer, 'fit', 'cover'),
            pad_color=self.background_color,
        )

        # 5. 최종 길이 컷팅
        stream = stream.trim(duration=duration).setpts('PTS-STARTPTS')
        stream = self._place_on_canvas(stream, pos_x, pos_y, duration)
        
        return (
            stream
            .filter('setsar', 1)
            .filter('fps', fps=self.target_fps, round='up')
            .filter('format', strategy.get_pixel_format())
        )

    def prepare_image(self, image_path: str, image_layer, duration: float, strategy):
        """
        [이미지 레이어 처리]
        이미지 파일을 입력받아 Ken Burns 효과 또는 단순 리사이징을 적용합니다.
        """
        # 이미지 입력 생성 (Loop=1)
        stream = ffmpeg.input(image_path, loop=1, t=duration)
        
        fit = getattr(image_layer, 'fit', 'cover')
        layer_w, layer_h, pos_x, pos_y = self._resolve_layer_bounds(getattr(image_layer, 'transform', None))
        full_canvas = layer_w == self.canvas_w and layer_h == self.canvas_h and pos_x == 0 and pos_y == 0
        
        if fit == 'cover' and duration > 0 and full_canvas:
            # Ken Burns 효과: 1.2배 확대 후 시간에 따라 Crop 이동
            w, h = self.canvas_w, self.canvas_h
            stream = (stream
                .filter('scale', w=f"{w}*1.2", h=f"{h}*1.2", force_original_aspect_ratio='increase')
                .filter('crop', w=w, h=h, 
                        x=f"(iw-{w})/2", 
                        y=f"(ih-{h})/2 + (t/{duration})*(ih-{h})*0.2")
            )
        else:
            # 정적 리사이징 + 캔버스 오버레이
            stream = strategy.apply_scale(
                stream,
                layer_w,
                layer_h,
                mode=fit,
                pad_color=self.background_color,
            )
            stream = self._place_on_canvas(stream, pos_x, pos_y, duration)
        
        return (
            stream
            .filter('setsar', 1)
            .filter('fps', fps=self.target_fps, round='up')
            .filter('format', strategy.get_pixel_format())
        )

    def _resolve_layer_bounds(self, transform) -> tuple[int, int, int, int]:
        if not transform:
            return self.canvas_w, self.canvas_h, 0, 0

        scale_x = float(getattr(transform, 'scaleX', 1.0) or 1.0)
        scale_y = float(getattr(transform, 'scaleY', 1.0) or 1.0)
        scale_x = scale_x if scale_x > 0 else 1.0
        scale_y = scale_y if scale_y > 0 else 1.0

        raw_w = float(getattr(transform, 'width', 0.0) or 0.0)
        raw_h = float(getattr(transform, 'height', 0.0) or 0.0)
        base_w = raw_w if raw_w > 1.0 else float(self.canvas_w)
        base_h = raw_h if raw_h > 1.0 else float(self.canvas_h)

        layer_w = max(int(round(base_w * scale_x)), 1)
        layer_h = max(int(round(base_h * scale_y)), 1)

        anchor = getattr(transform, 'anchor', None)
        anchor_x = float(getattr(anchor, 'x', 0.0)) if anchor else 0.0
        anchor_y = float(getattr(anchor, 'y', 0.0)) if anchor else 0.0

        x = int(round(float(getattr(transform, 'x', 0.0)) - (layer_w * anchor_x)))
        y = int(round(float(getattr(transform, 'y', 0.0)) - (layer_h * anchor_y)))
        return layer_w, layer_h, x, y

    def _place_on_canvas(self, stream, pos_x: int, pos_y: int, duration: float):
        canvas = ffmpeg.input(
            f"color=c={hex_to_ffmpeg_color(self.background_color)}:s={self.canvas_w}x{self.canvas_h}:r={self.target_fps}:d={duration}",
            f='lavfi',
        ).video
        return ffmpeg.overlay(canvas, stream, x=pos_x, y=pos_y, eof_action='pass')

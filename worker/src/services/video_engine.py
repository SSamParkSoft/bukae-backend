import ffmpeg
import os
import uuid
from src.dtos import Scene
from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg, rad_to_deg

class VideoEngine:
    def __init__(self, work_dir: str):
        self.work_dir = work_dir
        os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: str) -> str:
        output_filename = f"scene_{scene.sceneId}_{uuid.uuid4().hex[:6]}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        # 1. Image Layer Setup
        # loop=1, t=duration 설정
        inp = ffmpeg.input(image_path, loop=1, t=scene.duration)
        
        # 2. Image Fit Logic (Cover/Contain/Fill)
        pipeline = self._apply_image_fit(inp, scene.image)
        
        # 3. Text Overlay Logic
        if scene.text and scene.text.visible:
            pipeline = self._apply_text_overlay(pipeline, scene.text)
            
        # 4. Render
        (
            pipeline
            .output(output_path, vcodec='libx264', pix_fmt='yuv420p', r=30, preset='ultrafast')
            .run(overwrite_output=True, quiet=True)
        )
        
        return output_path

    def _apply_image_fit(self, stream, image_layer):
        """Cover, Contain, Fill 처리"""
        CANVAS_W = 1080
        CANVAS_H = 1920
        fit = image_layer.fit
        
        if fit == 'cover':
            # 비율 유지하며 꽉 채움 (Crop)
            return (
                stream
                .filter('scale', w=CANVAS_W, h=CANVAS_H, force_original_aspect_ratio='increase')
                .filter('crop', CANVAS_W, CANVAS_H)
            )
        elif fit == 'contain':
            # 비율 유지하며 여백 생김 (Pad)
            return (
                stream
                .filter('scale', w=CANVAS_W, h=CANVAS_H, force_original_aspect_ratio='decrease')
                .filter('pad', CANVAS_W, CANVAS_H, '(ow-iw)/2', '(oh-ih)/2', color='black')
            )
        else: # fill
            return stream.filter('scale', CANVAS_W, CANVAS_H)

    def _apply_text_overlay(self, stream, text_obj):
        """텍스트, 폰트, 외곽선, 그림자 적용"""
        
        # 좌표 변환 (Center -> Top-Left)
        tf_dict = text_obj.transform.model_dump()
        x, y = calculate_bbox_position(tf_dict)
        
        # 스타일 준비
        font_path = config.DEFAULT_FONT_PATH # 나중에 font family에 따라 경로 변경 로직 추가 필요
        font_size = text_obj.font.size
        font_color = hex_to_ffmpeg(text_obj.color)
        
        # FFmpeg drawtext 옵션 구성
        drawtext_options = {
            'text': text_obj.content,
            'fontfile': font_path,
            'fontsize': font_size,
            'fontcolor': font_color,
            'x': x,
            'y': y,
        }
        
        # Stroke (외곽선)
        if text_obj.stroke.enabled:
            drawtext_options['borderw'] = text_obj.stroke.width
            drawtext_options['bordercolor'] = hex_to_ffmpeg(text_obj.stroke.color)
            
        # Shadow (그림자)
        if text_obj.shadow.enabled:
            drawtext_options['shadowx'] = text_obj.shadow.offsetX
            drawtext_options['shadowy'] = text_obj.shadow.offsetY
            drawtext_options['shadowcolor'] = hex_to_ffmpeg(text_obj.shadow.color)

        return stream.drawtext(**drawtext_options)
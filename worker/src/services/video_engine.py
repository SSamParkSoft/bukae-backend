import ffmpeg
import os
import uuid
import logging
from src.dtos import Scene
from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color

logger = logging.getLogger(__name__)

class VideoEngine:
    def __init__(self, work_dir: str):
        self.work_dir = work_dir
        os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: str, voice_path: str = None) -> str:
        """
        [최종 수정] 음성 앞뒤에 여백을 추가하여 겹침을 방지하고 정확한 길이를 보장합니다.
        """
        output_filename = f"scene_{scene.sceneId}_{uuid.uuid4().hex[:6]}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        try:
            # 1. 트랜지션 시간 계산 (겹침 방지를 위한 여백 계산용)
            is_none = scene.transition.type == 'none' if scene.transition else False
            trans_dur = 0.0 if is_none else (scene.transition.duration if scene.transition else 0.5)
            half_trans = trans_dur / 2

            # 2. 오디오 스트림 설정
            if voice_path and os.path.exists(voice_path):
                probe = ffmpeg.probe(voice_path)
                voice_duration = float(probe['format']['duration'])
                
                # 실제 클립 길이 = 앞여백(half) + 음성 + 뒷여백(half) = 음성 + 트랜지션전체
                actual_duration = voice_duration + trans_dur
                
                audio_inp = (
                    ffmpeg.input(voice_path)
                    # 앞부분에 무음 삽입 (단위: ms)
                    .filter('adelay', f"{int(half_trans*1000)}|{int(half_trans*1000)}")
                    # 전체 길이에 맞춰 뒷부분 무음 채우기
                    .filter('apad', whole_dur=actual_duration)
                )
                logger.info(f"🔊 [VideoEngine] 씬 {scene.sceneId}: 음성({voice_duration}s) + 여백({trans_dur}s) 적용")
            else:
                actual_duration = max(scene.duration, 3.0)
                audio_inp = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=actual_duration)

            # 3. 비디오 스트림 생성 (계산된 실제 길이에 맞춤)
            video_inp = ffmpeg.input(image_path, loop=1, t=actual_duration)
            pipeline = self._apply_image_fit(video_inp, scene.image)
            
            # 4. 자막 오버레이 (폰트 에러 수정 반영)
            if scene.text and scene.text.visible:
                pipeline = self._apply_text_overlay(pipeline, scene.text)

            # 5. 인코딩 실행
            (
                ffmpeg
                .output(
                    pipeline,
                    audio_inp,
                    output_path, 
                    vcodec='libx264', pix_fmt='yuv420p', r=30, preset='ultrafast', acodec='aac'
                )
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            
            # [중요] Composer를 위해 DTO의 길이를 실제 렌더링된 길이로 업데이트
            scene.duration = actual_duration
            return output_path

        except ffmpeg.Error as e:
            error_log = e.stderr.decode('utf8') if e.stderr else "FFmpeg error"
            logger.error(f"❌ [VideoEngine] 씬 {scene.sceneId} 실패: {error_log}")
            raise RuntimeError(f"FFmpeg Error: {error_log}")

    def _apply_image_fit(self, stream, image_layer):
        CANVAS_W, CANVAS_H = 1080, 1920
        fit = image_layer.fit
        if fit == 'cover':
            return stream.filter('scale', w=CANVAS_W, h=CANVAS_H, force_original_aspect_ratio='increase').filter('crop', CANVAS_W, CANVAS_H).filter('setsar', 1)
        elif fit == 'contain':
            return stream.filter('scale', w=CANVAS_W, h=CANVAS_H, force_original_aspect_ratio='decrease').filter('pad', CANVAS_W, CANVAS_H, '(ow-iw)/2', '(oh-ih)/2', color='black').filter('setsar', 1)
        return stream.filter('scale', CANVAS_W, CANVAS_H).filter('setsar', 1)

    def _apply_text_overlay(self, stream, text_obj):
        x, y = calculate_bbox_position(text_obj.transform.model_dump())
        font_path = os.path.abspath(config.DEFAULT_FONT_PATH)
        
        # 도커/리눅스 환경 폰트 체크 및 이스케이프
        if not os.path.exists(font_path):
            font_path = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf"
        
        font_path_escaped = font_path.replace(':', '\\:').replace('\\', '/')

        drawtext_options = {
            'text': text_obj.content,
            'fontfile': font_path_escaped,
            'fontsize': text_obj.font.size,
            'fontcolor': hex_to_ffmpeg_color(text_obj.color),
            'x': x, 'y': y
            # 'shaping' 옵션은 제거됨 (호환성 문제)
        }
        
        if text_obj.stroke.enabled:
            drawtext_options['borderw'] = text_obj.stroke.width
            drawtext_options['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        return stream.drawtext(**drawtext_options)
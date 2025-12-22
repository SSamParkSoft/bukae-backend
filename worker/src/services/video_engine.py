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
        # 작업 디렉토리 존재 확인
        if not os.path.exists(work_dir):
            os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: str, voice_path: str = None) -> str:
        """
        [최종 최적화] 
        1. 음성 길이에 맞춰 비디오 길이를 완벽하게 동기화
        2. xfade 연산을 위해 모든 클립에 동일한 해상도/FPS/픽셀포맷 강제 적용
        3. 출력 시 -t 옵션을 주어 타임라인 이탈 방지
        """
        output_filename = f"scene_{scene.sceneId}_{uuid.uuid4().hex[:6]}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        try:
            # 1. 트랜지션 및 실제 렌더링 길이 계산
            # xfade를 위해 각 클립은 [앞 절반 트랜지션 + 음성 + 뒤 절반 트랜지션]의 길이를 가져야 함
            is_none = scene.transition.type == 'none' if scene.transition else True
            trans_dur = 0.0 if is_none else (scene.transition.duration if scene.transition else 0.5)
            half_trans = trans_dur / 2

            # 2. 오디오 스트림 구성 및 길이 확정
            if voice_path and os.path.exists(voice_path):
                probe = ffmpeg.probe(voice_path)
                voice_duration = float(probe['format']['duration'])
                # 전체 길이 = 음성 길이 + 트랜지션 여유분
                actual_duration = voice_duration + trans_dur
                
                audio_inp = (
                    ffmpeg.input(voice_path)
                    # 앞부분에 무음(half_trans) 삽입하여 음성이 중앙에 오게 함
                    .filter('adelay', f"{int(half_trans*1000)}|{int(half_trans*1000)}")
                    # 전체 길이에 도달할 때까지 뒷부분을 무음으로 채움
                    .filter('apad', whole_dur=actual_duration)
                )
                logger.info(f"🔊 [VideoEngine] 씬 {scene.sceneId}: 음성 {voice_duration}s + 여백 {trans_dur}s = 총 {actual_duration:.3f}s")
            else:
                # 음성이 없을 경우 기본 duration 사용 (최소 3초 보장)
                actual_duration = max(scene.duration, 3.0)
                audio_inp = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=actual_duration)

            # 3. 비디오 스트림 구성 (이미지 루프)
            # t=actual_duration을 주어 정확한 프레임 수만큼 생성
            video_inp = ffmpeg.input(image_path, loop=1, t=actual_duration)
            
            # 이미지 Fit (Scale/Crop) 적용
            pipeline = self._apply_image_fit(video_inp, scene.image)
            
            # 자막 오버레이 적용
            if scene.text and scene.text.visible:
                pipeline = self._apply_text_overlay(pipeline, scene.text)

            # 4. 최종 인코딩 및 출력
            # [중요] 모든 클립의 속성(r=30, pix_fmt, s=1080x1920)이 동일해야 Composer에서 끊기지 않음
            (
                ffmpeg
                .output(
                    pipeline,
                    audio_inp,
                    output_path,
                    vcodec='libx264',
                    pix_fmt='yuv420p',
                    r=30,                   # 프레임레이트 고정
                    t=f"{actual_duration:.3f}", # [핵심] 출력 파일 길이를 소수점까지 강제
                    acodec='aac',
                    strict='experimental',
                    preset='ultrafast'      # 개발/테스트 속도를 위해 사용
                )
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            
            # Composer가 xfade 오프셋을 계산할 수 있도록 DTO의 길이를 갱신
            scene.duration = actual_duration
            return output_path

        except ffmpeg.Error as e:
            error_log = e.stderr.decode('utf8') if e.stderr else "Unknown FFmpeg error"
            logger.error(f"❌ [VideoEngine] 씬 {scene.sceneId} 렌더링 실패: {error_log}")
            raise RuntimeError(f"FFmpeg Error in Scene {scene.sceneId}: {error_log}")

    def _apply_image_fit(self, stream, image_layer):
        """이미지를 1080x1920 캔버스에 맞춤"""
        CANVAS_W, CANVAS_H = 1080, 1920
        fit = image_layer.fit if image_layer.fit else 'cover'
        
        if fit == 'cover':
            return (stream
                    .filter('scale', w=CANVAS_W, h=CANVAS_H, force_original_aspect_ratio='increase')
                    .filter('crop', CANVAS_W, CANVAS_H)
                    .filter('setsar', 1))
        elif fit == 'contain':
            return (stream
                    .filter('scale', w=CANVAS_W, h=CANVAS_H, force_original_aspect_ratio='decrease')
                    .filter('pad', CANVAS_W, CANVAS_H, '(ow-iw)/2', '(oh-ih)/2', color='black')
                    .filter('setsar', 1))
        
        # 'fill' 또는 기본값
        return stream.filter('scale', CANVAS_W, CANVAS_H).filter('setsar', 1)

    def _apply_text_overlay(self, stream, text_obj):
        """텍스트 자막 오버레이"""
        x_pos, y_pos = calculate_bbox_position(text_obj.transform.model_dump())
        
        # 폰트 경로 확인 및 이스케이프 처리
        font_path = os.path.abspath(config.DEFAULT_FONT_PATH)
        if not os.path.exists(font_path):
            # 도커 기본 경로 재확인
            font_path = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf"
            
        # FFmpeg 특수문자 이스케이프 (경로 내 콜론 등)
        font_path_fixed = font_path.replace(':', '\\:').replace('\\', '/')

        drawtext_args = {
            'text': text_obj.content,
            'fontfile': font_path_fixed,
            'fontsize': text_obj.font.size,
            'fontcolor': hex_to_ffmpeg_color(text_obj.color),
            'x': x_pos,
            'y': y_pos
        }
        
        # 테두리 설정
        if hasattr(text_obj, 'stroke') and text_obj.stroke.enabled:
            drawtext_args['borderw'] = text_obj.stroke.width
            drawtext_args['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        return stream.drawtext(**drawtext_args)
import ffmpeg
import os
import uuid
import glob
import logging
from src.dtos import Scene
from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color

logger = logging.getLogger(__name__)

class VideoEngine:
    """
    단일 씬(Scene)을 렌더링하는 엔진입니다.
    이미지 1장 + 텍스트 + 음성(TTS)을 합쳐서 하나의 MP4 파일로 만듭니다.
    """

    def __init__(self, work_dir: str):
        self.work_dir = work_dir
        os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: str, voice_path: str = None) -> str:
        """
        [수정본] 음성 길이에 맞춰 영상을 생성하고, 음성 겹침 및 폰트 깨짐 방지 로직이 포함되었습니다.
        """
        output_filename = f"scene_{scene.sceneId}_{uuid.uuid4().hex[:6]}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        try:
            # 1. 오디오 스트림 설정 및 실제 길이(Duration) 파악
            actual_duration = scene.duration # 기본값
            
            if voice_path and os.path.exists(voice_path):
                # ffprobe로 실제 길이를 가져옴
                probe = ffmpeg.probe(voice_path)
                actual_duration = float(probe['format']['duration'])
                
                # [개선] 음성 겹침 방지: 오디오를 정확한 길이만큼 자르고 타임스탬프 재설정
                audio_inp = (
                    ffmpeg.input(voice_path)
                    .filter('atrim', duration=actual_duration)
                    .filter('asetpts', 'PTS-STARTPTS')
                )
                logger.info(f"🔊 [VideoEngine] 씬 {scene.sceneId}: 실제 음성 길이({actual_duration}s) 적용 및 트리밍 완료")
            else:
                # 음성이 없으면 무음 생성
                audio_inp = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=actual_duration)
                logger.info(f"0️⃣ [VideoEngine] 씬 {scene.sceneId}: 음성 없음, 기본 길이({actual_duration}s) 적용")

            # 2. 비디오 스트림 생성
            video_inp = ffmpeg.input(image_path, loop=1, t=actual_duration)

            # 3. 이미지 필터 적용 (Fit 로직)
            pipeline = self._apply_image_fit(video_inp, scene.image)
            
            # 4. 자막 오버레이 적용 (폰트 깨짐 방지 로직 포함)
            if scene.text and scene.text.visible:
                pipeline = self._apply_text_overlay(pipeline, scene.text)

            # 5. 최종 인코딩 (비디오/오디오 스트림 결합)
            logger.info(f"🚀 [VideoEngine] 씬 {scene.sceneId} 인코딩 시작...")
            (
                ffmpeg
                .output(
                    pipeline,
                    audio_inp,
                    output_path, 
                    vcodec='libx264', 
                    pix_fmt='yuv420p', 
                    r=30, 
                    preset='ultrafast',
                    acodec='aac',
                    # 각 스트림의 길이를 명시했으므로 shortest는 안정 장치로만 사용
                    shortest=None 
                )
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            
            # [중요] 나중에 Composer가 전환 효과 오프셋을 계산할 수 있도록 DTO의 duration을 업데이트
            scene.duration = actual_duration
            
            logger.info(f"✅ [VideoEngine] 씬 {scene.sceneId} 생성 완료: {output_path}")
            return output_path

        except ffmpeg.Error as e:
            error_log = e.stderr.decode('utf8') if e.stderr else "No stderr captured"
            logger.error(f"❌ [VideoEngine] 씬 {scene.sceneId} FFmpeg 실패: {error_log}")
            raise RuntimeError(f"FFmpeg Error: {error_log}")
        except Exception as e:
            logger.error(f"❌ [VideoEngine] 일반 에러: {e}", exc_info=True)
            raise e

    def _apply_image_fit(self, stream, image_layer):
        CANVAS_W, CANVAS_H = 1080, 1920
        fit = image_layer.fit
        
        if fit == 'cover':
            return (
                stream
                .filter('scale', w=CANVAS_W, h=CANVAS_H, force_original_aspect_ratio='increase')
                .filter('crop', CANVAS_W, CANVAS_H)
                .filter('setsar', 1)
            )
        elif fit == 'contain':
            return (
                stream
                .filter('scale', w=CANVAS_W, h=CANVAS_H, force_original_aspect_ratio='decrease')
                .filter('pad', CANVAS_W, CANVAS_H, '(ow-iw)/2', '(oh-ih)/2', color='black')
                .filter('setsar', 1)
            )
        else: # fill
            return (
                stream
                .filter('scale', CANVAS_W, CANVAS_H)
                .filter('setsar', 1)
            )

    def _apply_text_overlay(self, stream, text_obj):
        """
        [오류 수정] 지원되지 않는 shaping 옵션을 제거하고 폰트 체크를 강화합니다.
        """
        tf_dict = text_obj.transform.model_dump()
        x, y = calculate_bbox_position(tf_dict)
        
        # 1. 폰트 경로 절대 경로화
        font_raw_path = os.path.abspath(config.DEFAULT_FONT_PATH)
        
        # 폰트 파일 존재 여부 재확인 (로그 출력)
        if not os.path.exists(font_raw_path):
            logger.error(f"❌ [Font Error] 폰트 파일이 경로에 없습니다: {font_raw_path}")
            # 파일이 없으면 자막 없이 영상만이라도 나오게 스트림 반환 (선택 사항)
            # return stream 
        
        # FFmpeg 이스케이프 처리
        font_path = font_raw_path.replace(':', '\\:').replace('\\', '/')

        font_size = text_obj.font.size
        font_color = hex_to_ffmpeg_color(text_obj.color)
        
        # 2. drawtext 옵션 설정 (shaping 옵션 제거)
        drawtext_options = {
            'text': text_obj.content,
            'fontfile': font_path,
            'fontsize': font_size,
            'fontcolor': font_color,
            'x': x,
            'y': y,
            # 'shaping': 'complex'  <-- 이 줄이 에러의 원인이므로 삭제했습니다.
        }
        
        if text_obj.stroke.enabled:
            drawtext_options['borderw'] = text_obj.stroke.width
            drawtext_options['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        if text_obj.shadow.enabled:
            drawtext_options['shadowx'] = text_obj.shadow.offsetX
            drawtext_options['shadowy'] = text_obj.shadow.offsetY
            drawtext_options['shadowcolor'] = hex_to_ffmpeg_color(text_obj.shadow.color)

        return stream.drawtext(**drawtext_options)
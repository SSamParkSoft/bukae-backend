import ffmpeg
import os
import uuid
import glob
import logging  # [추가] 로깅 모듈
from src.dtos import Scene
from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color

# [설정] 로거 초기화 (Celery 로그 포맷을 따르게 됨)
logger = logging.getLogger(__name__)

class VideoEngine:
    """
    단일 씬(Scene)을 렌더링하는 엔진입니다.
    이미지 1장 + 텍스트 + 효과를 합쳐서 하나의 짧은 MP4 파일로 만듭니다.
    """

    def __init__(self, work_dir: str):
        self.work_dir = work_dir
        os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: str) -> str:
        """
        [메인 함수] 씬 정보(DTO)와 로컬 이미지 경로를 받아 MP4 파일을 생성합니다.
        """
        output_filename = f"scene_{scene.sceneId}_{uuid.uuid4().hex[:6]}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        # [INFO] 작업 시작 로그
        logger.info(f"🎬 [VideoEngine] 씬 {scene.sceneId} 렌더링 시작 (Duration: {scene.duration}s)")
        logger.debug(f"   - 소스: {image_path} -> 타겟: {output_path}")

        try:
            # 1. 스트림 생성
            video_inp = ffmpeg.input(image_path, loop=1, t=scene.duration)
            
            # [Audio] 무음 오디오 생성 (필수)
            audio_inp = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=scene.duration)

            # 2. 필터 적용
            logger.info(f"🖼️ [VideoEngine] 이미지 필터 적용 (Fit: {scene.image.fit})")
            pipeline = self._apply_image_fit(video_inp, scene.image)
            
            if scene.text and scene.text.visible:
                logger.info(f"📝 [VideoEngine] 자막 오버레이 적용 (내용: '{scene.text.content[:10]}...')")
                pipeline = self._apply_text_overlay(pipeline, scene.text)

            # 3. 인코딩 실행
            logger.info(f"🚀 [VideoEngine] FFmpeg 인코딩 수행 중...")
            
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
                    shortest=None
                )
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            
            logger.info(f"✅ [VideoEngine] 씬 {scene.sceneId} 생성 완료!")
            return output_path

        except ffmpeg.Error as e:
            # [ERROR] FFmpeg 내부 에러 로그 캡처
            error_log = e.stderr.decode('utf8') if e.stderr else "No stderr captured"
            logger.error(f"❌ [VideoEngine] 씬 {scene.sceneId} FFmpeg 실패!")
            logger.error(f"--- FFmpeg Log ---\n{error_log}\n------------------")
            raise RuntimeError(f"FFmpeg Error: {error_log}")
            
        except Exception as e:
            # [ERROR] 일반 파이썬 에러 (스택트레이스 포함)
            logger.error(f"❌ [VideoEngine] 알 수 없는 에러 발생: {e}", exc_info=True)
            raise e

    def _apply_image_fit(self, stream, image_layer):
        CANVAS_W = 1080
        CANVAS_H = 1920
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
        tf_dict = text_obj.transform.model_dump()
        x, y = calculate_bbox_position(tf_dict)
        
        font_path = config.DEFAULT_FONT_PATH
        
        # 폰트 Fallback 로직
        if not os.path.exists(font_path):
            logger.warning(f"⚠️ [Font] 설정된 폰트({font_path}) 부재. 시스템 폰트 검색 중...")
            
            common_paths = [
                "/usr/share/fonts/truetype/nanum/NanumGothic.ttf",
                "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
            ]
            
            found = False
            for path in common_paths:
                if os.path.exists(path):
                    font_path = path
                    found = True
                    logger.info(f"   -> 대체 폰트 발견: {font_path}")
                    break
            
            if not found:
                system_fonts = glob.glob("/usr/share/fonts/**/*.ttf", recursive=True)
                if system_fonts:
                    font_path = system_fonts[0]
                    logger.info(f"   -> 시스템 임의 폰트 사용: {font_path}")
                else:
                    logger.error("❌ [Font] 사용 가능한 폰트가 시스템에 없습니다. 자막 스킵.")
                    return stream

        font_size = text_obj.font.size
        font_color = hex_to_ffmpeg_color(text_obj.color)
        
        # [DEBUG] 상세 좌표 정보는 DEBUG 레벨로 (평소엔 안 보임)
        logger.debug(f"   - 폰트: {os.path.basename(font_path)} | 크기: {font_size} | 위치: ({x}, {y})")

        drawtext_options = {
            'text': text_obj.content,
            'fontfile': font_path,
            'fontsize': font_size,
            'fontcolor': font_color,
            'x': x,
            'y': y,
        }
        
        if text_obj.stroke.enabled:
            drawtext_options['borderw'] = text_obj.stroke.width
            drawtext_options['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        if text_obj.shadow.enabled:
            drawtext_options['shadowx'] = text_obj.shadow.offsetX
            drawtext_options['shadowy'] = text_obj.shadow.offsetY
            drawtext_options['shadowcolor'] = hex_to_ffmpeg_color(text_obj.shadow.color)

        return stream.drawtext(**drawtext_options)
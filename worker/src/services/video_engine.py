import ffmpeg
import os
import uuid
from src.dtos import Scene
from src.config import config
# [중요] 함수 이름 확인
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color, rad_to_deg

class VideoEngine:
    """
    단일 씬(Scene)을 렌더링하는 엔진입니다.
    이미지 1장 + 텍스트 + 효과를 합쳐서 하나의 짧은 MP4 파일로 만듭니다.
    """

    def __init__(self, work_dir: str):
        self.work_dir = work_dir
        os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: str) -> str:
        # ... (상단 동일) ...
        output_filename = f"scene_{scene.sceneId}_{uuid.uuid4().hex[:6]}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        print(f"🎬 [VideoEngine] 씬 {scene.sceneId} 렌더링 준비 시작 (Duration: {scene.duration}s)")

        try:
            # 1. 영상 스트림 생성 (이미지 -> 동영상)
            video_inp = ffmpeg.input(image_path, loop=1, t=scene.duration)
            
            # [추가] 2. 무음 오디오 스트림 생성 (필수! 합치기 에러 방지용)
            # anullsrc: 무음 소스, r=44100: 샘플레이트, cl=stereo: 채널
            # t=scene.duration: 영상 길이만큼 무음 생성
            audio_inp = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=scene.duration)

            # 3. 이미지 필터 (Fit)
            pipeline = self._apply_image_fit(video_inp, scene.image)
            
            # 4. 자막 필터
            if scene.text and scene.text.visible:
                pipeline = self._apply_text_overlay(pipeline, scene.text)

            # 5. 최종 렌더링 (영상 + 오디오 합치기)
            # output 함수에 audio_inp를 같이 넣어줍니다.
            # aac 코덱 사용 (호환성 좋음)
            print(f"🚀 [VideoEngine] FFmpeg 인코딩 (Video + Silent Audio)...")
            (
                ffmpeg
                .output(
                    pipeline,           # 처리된 영상 스트림
                    audio_inp,          # 무음 오디오 스트림
                    output_path, 
                    vcodec='libx264', 
                    pix_fmt='yuv420p', 
                    r=30, 
                    preset='ultrafast',
                    acodec='aac',       # 오디오 코덱 추가
                    shortest=None       # 영상/오디오 중 짧은 쪽에 맞춤 (보통 같음)
                )
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            
            print(f"✅ [VideoEngine] 씬 {scene.sceneId} 렌더링 성공 완료!")
            return output_path

        except ffmpeg.Error as e:
            # ... (에러 처리 로직 동일) ...
            error_log = e.stderr.decode('utf8') if e.stderr else "No stderr captured"
            print(f"❌ [VideoEngine] 씬 {scene.sceneId} FFmpeg 렌더링 실패!")
            print(error_log)
            raise RuntimeError(f"FFmpeg Error: {error_log}")

        except ffmpeg.Error as e:
            # FFmpeg 에러 로그 상세 출력
            error_log = e.stderr.decode('utf8') if e.stderr else "No stderr captured"
            print(f"❌ [VideoEngine] 씬 {scene.sceneId} FFmpeg 렌더링 실패!")
            print("==================== [FFmpeg Error Log] ====================")
            print(error_log)
            print("============================================================")
            raise RuntimeError(f"FFmpeg Error: {error_log}")
        except Exception as e:
            print(f"❌ [VideoEngine] 알 수 없는 에러 발생: {e}")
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
        # 1. 좌표 변환
        tf_dict = text_obj.transform.model_dump()
        x, y = calculate_bbox_position(tf_dict)
        
        # 2. 폰트 및 스타일
        font_path = config.DEFAULT_FONT_PATH
        
        # 폰트 파일 존재 여부 확인 로그
        if not os.path.exists(font_path):
            print(f"⚠️ [Warning] 폰트 파일이 없습니다: {font_path}")
        
        font_size = text_obj.font.size
        font_color = hex_to_ffmpeg_color(text_obj.color)
        
        print(f"   - 폰트 설정: {font_path}, 크기: {font_size}, 위치: ({x}, {y})")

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
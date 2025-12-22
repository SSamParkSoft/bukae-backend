import ffmpeg
import os
import uuid
import logging
import glob
from typing import Optional, Tuple
from src.dtos import Scene
from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color

logger = logging.getLogger(__name__)

class VideoEngine:
    """
    [현업 실무급 비디오 렌더링 엔진]
    - 정밀도: 소수점 3자리 단위 타임라인 제어로 오디오-비디오 싱크 보장
    - 일관성: 모든 클립의 해상도(1080x1920), FPS(30), 색상영역(yuv420p) 강제 통일
    - 유연성: 폴더 기반 동적 폰트 로딩 및 굵기(Weight) 대응
    """

    # 캔버스 및 인코딩 상수 설정
    CANVAS_W = 1080
    CANVAS_H = 1920
    DEFAULT_FPS = 30
    DEFAULT_PIX_FMT = 'yuv420p'
    DEFAULT_CRF = 21

    def __init__(self, work_dir: str):
        self.work_dir = work_dir
        if not os.path.exists(work_dir):
            os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: str, voice_path: Optional[str] = None) -> str:
        """
        개별 씬(Scene)을 규격화된 MP4 클립으로 인코딩합니다.
        """
        output_filename = f"scene_{scene.sceneId}_{uuid.uuid4().hex[:6]}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        # 리소스 존재 여부 선검증
        if not os.path.exists(image_path):
            raise FileNotFoundError(f"이미지 파일을 찾을 수 없습니다: {image_path}")

        try:
            # 1. 트랜지션 및 렌더링 길이 계산 (XFade 겹침 구간 고려)
            is_none = scene.transition.type == 'none' if scene.transition else True
            trans_dur = 0.0 if is_none else (scene.transition.duration or 0.5)
            half_trans = trans_dur / 2

            # 2. 오디오 스트림 준비 (앞뒤 무음 패딩 포함)
            actual_duration, audio_stream = self._prepare_audio(voice_path, trans_dur, half_trans, scene.duration)

            # 3. 비디오 스트림 구성
            video_stream = ffmpeg.input(image_path, loop=1, t=actual_duration)
            
            # 이미지 리사이징 (Scale & Crop)
            video_stream = self._apply_image_fit(video_stream, scene.image)
            
            # 자막 레이어 추가 (동적 폰트 적용)
            if scene.text and scene.text.visible:
                video_stream = self._apply_text_overlay(video_stream, scene.text)

            # 4. 최종 인코딩 실행
            logger.info(f"🎬 [VideoEngine] 씬 {scene.sceneId} 렌더링 개시: {actual_duration:.3f}s")
            self._execute_ffmpeg(video_stream, audio_stream, output_path, actual_duration)

            # Composer가 참고하도록 실제 렌더링된 길이를 DTO에 업데이트
            scene.duration = actual_duration
            return output_path

        except ffmpeg.Error as e:
            stderr = e.stderr.decode('utf8') if e.stderr else "상세 로그 없음"
            logger.error(f"❌ [VideoEngine] FFmpeg 에러 발생 (Scene {scene.sceneId}):\n{stderr}")
            raise RuntimeError(f"씬 {scene.sceneId} 렌더링 실패")

    def _prepare_audio(self, voice_path: Optional[str], trans_dur: float, half_trans: float, fallback_dur: float) -> Tuple[float, ffmpeg.nodes.FilterableStream]:
        """음성 파일의 길이를 측정하고 트랜지션용 여백을 추가합니다."""
        if voice_path and os.path.exists(voice_path):
            probe = ffmpeg.probe(voice_path)
            voice_duration = float(probe['format']['duration'])
            
            # 실제 클립 길이 = 앞 여백 + 음성 + 뒤 여백
            actual_duration = voice_duration + trans_dur
            
            # adelay 필터는 ms 단위를 사용함
            delay_ms = int(half_trans * 1000)
            audio = (
                ffmpeg.input(voice_path)
                .filter('adelay', f"{delay_ms}|{delay_ms}") # 스테레오 지연
                .filter('apad', whole_dur=actual_duration)   # 부족한 부분 무음 채우기
            )
        else:
            # 음성이 없을 경우 기본 설정된 길이를 사용 (최소 3초)
            actual_duration = max(fallback_dur, 3.0)
            audio = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=actual_duration)
            
        return actual_duration, audio

    def _execute_ffmpeg(self, v_stream, a_stream, output_path, duration):
        """FFmpeg 프로세스를 실행합니다. (성능 최적화 옵션 포함)"""
        (
            ffmpeg
            .output(
                v_stream,
                a_stream,
                output_path,
                vcodec='libx264',
                acodec='aac',
                pix_fmt=self.DEFAULT_PIX_FMT,
                r=self.DEFAULT_FPS,
                crf=self.DEFAULT_CRF,
                preset='fast',            # 인코딩 속도와 품질 간의 균형
                t=f"{duration:.3f}",      # 출력 길이를 소수점까지 강제 제한
                threads=4,                # 멀티스레딩 활용
                loglevel='warning'
            )
            .overwrite_output()
            .run(capture_stdout=True, capture_stderr=True)
        )

    def _apply_image_fit(self, stream, image_layer):
        """이미지를 캔버스 크기에 맞춰 변환합니다."""
        fit = getattr(image_layer, 'fit', 'cover')
        
        if fit == 'cover':
            # 화면을 가득 채우고 남는 부분을 자름 (Shortform 최적화)
            stream = (stream
                      .filter('scale', w=self.CANVAS_W, h=self.CANVAS_H, force_original_aspect_ratio='increase')
                      .filter('crop', self.CANVAS_W, self.CANVAS_H))
        else:
            # 이미지 전체가 보이도록 비율을 맞추고 검은 여백 추가
            stream = (stream
                      .filter('scale', w=self.CANVAS_W, h=self.CANVAS_H, force_original_aspect_ratio='decrease')
                      .filter('pad', self.CANVAS_W, self.CANVAS_H, '(ow-iw)/2', '(oh-ih)/2', color='black'))
        
        # 픽셀 가로세로비(SAR)를 1:1로 고정하여 찌그러짐 방지
        return stream.filter('setsar', 1).filter('format', self.DEFAULT_PIX_FMT)

    def _apply_text_overlay(self, stream, text_obj):
        """
        [폰트 로직 고도화]
        폴더 구조(/custom/폰트명/폰트파일)에서 동적으로 파일을 찾아 자막을 생성합니다.
        """
        x_pos, y_pos = calculate_bbox_position(text_obj.transform.model_dump())
        
        # 1. 폰트 폴더 확인 (Java에서 보낸 fontFamily와 폴더명이 일치해야 함)
        font_id = getattr(text_obj.font, 'family', 'NanumGothicBold')
        font_dir = f"/usr/share/fonts/truetype/custom/{font_id}"
        
        # 2. 해당 폴더 내에서 .ttf 또는 .otf 파일 탐색
        font_files = glob.glob(f"{font_dir}/*.ttf") + glob.glob(f"{font_dir}/*.otf")
        
        if font_files and os.path.exists(font_files[0]):
            font_path = font_files[0]
        else:
            # 폰트가 없을 경우 도커 이미지 기본 폰트로 폴백
            logger.warning(f"⚠️ 폰트 경로를 찾을 수 없음: {font_dir}, 나눔고딕으로 대체합니다.")
            font_path = "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf"
            
        # 3. FFmpeg 필터 경로 이스케이프 (경로 내 콜론 등의 특수문자 처리)
        font_path_fixed = font_path.replace(':', '\\:').replace('\\', '/')

        drawtext_args = {
            'text': text_obj.content,
            'fontfile': font_path_fixed,
            'fontsize': text_obj.font.size,
            'fontcolor': hex_to_ffmpeg_color(text_obj.color),
            'x': x_pos,
            'y': y_pos,
            'fix_bounds': True # 텍스트가 화면 경계를 벗어나지 않도록 보정
        }
        
        # 자막 테두리 설정 (Stroke)
        if hasattr(text_obj, 'stroke') and text_obj.stroke.enabled:
            drawtext_args['borderw'] = text_obj.stroke.width
            drawtext_args['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        return stream.drawtext(**drawtext_args)
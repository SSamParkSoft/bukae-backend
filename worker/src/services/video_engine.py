import ffmpeg
import os
import logging
import glob
from typing import Optional, Tuple
from src.dtos import Scene
from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color

# 로거 설정
logger = logging.getLogger(__name__)

class VideoEngine:
    """
    [t3.small 최적화 및 멀티라인 자막 대응 엔진]
    - 개행 지원: \n 문자를 인식하여 다중 행 자막 렌더링
    - 수직 보정: 여러 줄일 때 전체 블록 높이를 계산하여 중앙 정렬 유지
    - 자원 제어: threads=1, preset=superfast 설정을 통한 OOM 방지
    """

    # 표준 규격 (1080x1920 세로형 영상)
    CANVAS_W = 1080
    CANVAS_H = 1920
    DEFAULT_FPS = 30
    DEFAULT_PIX_FMT = 'yuv420p'

    def __init__(self, work_dir: str):
        self.work_dir = work_dir
        if not os.path.exists(work_dir):
            os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: str, voice_path: Optional[str] = None) -> str:
        """개별 씬을 고정된 파일명(scene_{id}.mp4)으로 렌더링합니다."""
        output_filename = f"scene_{scene.sceneId}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        if not os.path.exists(image_path):
            raise FileNotFoundError(f"이미지 리소스 누락: {image_path}")

        try:
            # 1. 트랜지션 및 오디오 타임라인 준비
            is_none = scene.transition.type == 'none' if scene.transition else True
            trans_dur = 0.0 if is_none else (scene.transition.duration or 0.5)
            half_trans = trans_dur / 2

            actual_duration, audio_stream = self._prepare_audio(voice_path, trans_dur, half_trans, scene.duration)

            # 2. 비디오 스트림 기본 구성
            video_stream = ffmpeg.input(image_path, loop=1, t=actual_duration)
            video_stream = self._apply_image_fit(video_stream, scene.image)
            
            # 3. [핵심] 개행 지원 자막 오버레이 적용
            if scene.text and scene.text.visible:
                video_stream = self._apply_text_overlay(video_stream, scene.text)

            # 4. 최종 인코딩 실행
            logger.info(f"🎬 [VideoEngine] 씬 {scene.sceneId} 렌더링 시작 ({actual_duration:.3f}s)")
            self._execute_ffmpeg(video_stream, audio_stream, output_path, actual_duration)

            scene.duration = actual_duration
            return output_path

        except ffmpeg.Error as e:
            stderr = e.stderr.decode('utf8') if e.stderr else "상세 로그 없음"
            logger.error(f"❌ [VideoEngine] FFmpeg 에러:\n{stderr}")
            raise RuntimeError(f"씬 {scene.sceneId} 렌더링 실패")

    def _apply_text_overlay(self, stream, text_obj):
        """
        [리팩토링 포인트]
        - 개행(\n)에 따른 텍스트 블록 전체 높이 계산
        - Anchor Y 값에 따른 수직 좌표(Y) 오프셋 보정
        """
        # 1. 기준 좌표 산출 (Transform 정보 기반)
        raw_x, raw_y = calculate_bbox_position(text_obj.transform.model_dump())
        
        # 2. 개행 처리 및 블록 높이 계산
        content = text_obj.content.replace('\r', '') # Windows 개행 코드 정제
        lines = content.split('\n')
        line_count = len(lines)
        
        font_size = text_obj.font.size
        line_spacing = font_size * 0.2  # 줄 간격을 폰트 크기의 20%로 설정
        
        # 전체 텍스트 블록 높이 = (폰트 높이 * 줄 수) + (간격 * (줄 수-1))
        total_block_height = (font_size * line_count) + (line_spacing * (line_count - 1))

        # 3. Y축 좌표 보정 (수직 중앙 정렬 핵심 ✨)
        # FFmpeg drawtext는 지정한 y를 첫 줄의 상단으로 인식함.
        # Anchor가 중앙(0.5)일 경우, 블록 높이의 절반만큼 위로 올려야 정확히 중앙에 위치함.
        anchor_y = text_obj.transform.anchor.y
        corrected_y = raw_y - (total_block_height * anchor_y)

        # 4. 폰트 경로 확보
        font_path = self._get_font_path(getattr(text_obj.font, 'family', 'NanumGothicBold'))

        # 5. FFmpeg drawtext 필터 구성
        drawtext_args = {
            'text': content,
            'fontfile': font_path,
            'fontsize': font_size,
            'fontcolor': hex_to_ffmpeg_color(text_obj.color),
            'x': raw_x,
            'y': corrected_y,
            'line_spacing': line_spacing, # 행간 추가
            'fix_bounds': True,           # 화면 경계 이탈 방지
            'align': text_obj.alignment or 'center' # 자막 박스 내 텍스트 정렬
        }
        
        # 테두리(Stroke) 적용
        if hasattr(text_obj, 'stroke') and text_obj.stroke.enabled:
            drawtext_args['borderw'] = text_obj.stroke.width
            drawtext_args['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        return stream.drawtext(**drawtext_args)

    def _get_font_path(self, font_family: str) -> str:
        base_path = getattr(config, 'DEFAULT_FONT_PATH', '/usr/share/fonts/truetype/custom')
        font_dir = os.path.join(base_path, font_family)
        font_files = glob.glob(f"{font_dir}/*.ttf") + glob.glob(f"{font_dir}/*.otf")
        
        if font_files and os.path.exists(font_files[0]):
            return font_files[0].replace(':', '\\:').replace('\\', '/')
        return "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf"

    def _prepare_audio(self, voice_path, trans_dur, half_trans, fallback_dur):
        if voice_path and os.path.exists(voice_path):
            probe = ffmpeg.probe(voice_path)
            voice_duration = float(probe['format']['duration'])
            actual_duration = voice_duration + trans_dur
            delay_ms = int(half_trans * 1000)
            audio = (
                ffmpeg.input(voice_path)
                .filter('adelay', f"{delay_ms}|{delay_ms}")
                .filter('apad', whole_dur=actual_duration)
            )
        else:
            actual_duration = max(fallback_dur, 3.0)
            audio = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=actual_duration)
        return actual_duration, audio

    def _execute_ffmpeg(self, v_stream, a_stream, output_path, duration):
        """t3.small 환경용 저사양 최적화 옵션"""
        (
            ffmpeg
            .output(
                v_stream, a_stream, output_path,
                vcodec='libx264', acodec='aac',
                pix_fmt=self.DEFAULT_PIX_FMT, r=self.DEFAULT_FPS,
                crf=23, preset='superfast',
                t=f"{duration:.3f}", threads=1, loglevel='warning'
            )
            .overwrite_output()
            .run(capture_stdout=True, capture_stderr=True)
        )

    def _apply_image_fit(self, stream, image_layer):
        fit = getattr(image_layer, 'fit', 'cover')
        if fit == 'cover':
            stream = (stream
                      .filter('scale', w=self.CANVAS_W, h=self.CANVAS_H, force_original_aspect_ratio='increase')
                      .filter('crop', self.CANVAS_W, self.CANVAS_H))
        else:
            stream = (stream
                      .filter('scale', w=self.CANVAS_W, h=self.CANVAS_H, force_original_aspect_ratio='decrease')
                      .filter('pad', self.CANVAS_W, self.CANVAS_H, '(ow-iw)/2', '(oh-ih)/2', color='black'))
        return stream.filter('setsar', 1).filter('format', self.DEFAULT_PIX_FMT)
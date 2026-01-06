import ffmpeg
import os
import logging
import glob
from typing import Optional, Tuple
from src.dtos import Scene
from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color
from src.logger import get_logger
from src.exceptions import RenderingError, ErrorCode, WorkerError



class VideoEngine:
    """
    [Core Engine: 장면 렌더링 & 이펙트 처리]
    FFmpeg를 사용하여 개별 Scene을 영상 파일(.mp4)로 변환합니다.
    AWS EC2 t3.small (2vCPU, 2GB RAM) 환경에 맞춰 극한의 최적화가 적용되어 있습니다.

    * 주요 기술:
    1. Low-Resource Optimization: `threads=1`, `preset=superfast`로 CPU 스파이크 및 OOM 방지.
    2. Smart Typography: 긴 텍스트의 자동 개행(\n) 및 폰트 메트릭 계산을 통한 수직 중앙 정렬.
    3. Kinetic Animation: 수식을 이용한 텍스트 등장 효과(Fade In + Slide Up)를 FFmpeg 필터로 구현.
    """

    # 표준 규격 (1080x1920 세로형 영상)
    CANVAS_W = 1080
    CANVAS_H = 1920
    DEFAULT_FPS = 30
    DEFAULT_PIX_FMT = 'yuv420p'



    def __init__(self, work_dir: str, task_id: str):
        self.work_dir = work_dir
        self.logger = get_logger(__name__, job_id=task_id)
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
            video_stream = self._apply_image_fit(video_stream, scene.image, actual_duration)
            
            # 3. [핵심] 개행 지원 자막 오버레이 적용
            if scene.text and scene.text.visible:
                video_stream = self._apply_text_overlay(video_stream, scene.text)

            # 4. 최종 인코딩 실행
            self.logger.info(f"🎬 [VideoEngine] 씬 {scene.sceneId} 렌더링 시작 ({actual_duration:.3f}s)")
            self._execute_ffmpeg(video_stream, audio_stream, output_path, actual_duration)

            scene.duration = actual_duration
            return output_path

        except ffmpeg.Error as e:
            stderr = e.stderr.decode('utf8') if e.stderr else "상세 로그 없음"
            self.logger.error(f"❌ [VideoEngine] FFmpeg 에러:\n{stderr}")
            raise RenderingError(
                f"씬 {scene.sceneId} 렌더링에 실패했습니다.", 
                details={"sceneId": scene.sceneId, "stderr": stderr},
                original_exception=e
            )

    def _apply_text_overlay(self, stream, text_obj):
        """
        [리팩토링] FFmpeg 호환성 문제를 해결한 자막 렌더링
        - align 옵션 제거 (버전 호환성 방지)
        - 개행(\n) 및 수직 좌표 보정 로직 유지
        """
        raw_x, raw_y = calculate_bbox_position(text_obj.transform.model_dump())
        
        # [Text-Preprocessing]
        # 1. 윈도우 개행(\r) 제거
        # 2. 프론트엔드 커스텀 개행 문자('|||')를 표준 개행(\n)으로 변환
        # 3. [Smart Wrapping] 화면 폭에 맞춰 자동 줄바꿈 적용
        raw_content = text_obj.content.replace('\r', '').replace('|||', '\n')
        
        # 캔버스 여백(Padding)을 고려한 최대 허용 폭 (좌우 10% 여백 가정)
        max_width = self.CANVAS_W * 0.8 
        content = self._wrap_text(raw_content, text_obj.font.size, max_width)
        
        lines = content.split('\n')
        line_count = len(lines)
        
        font_size = text_obj.font.size
        line_spacing = font_size * 0.2
        total_block_height = (font_size * line_count) + (line_spacing * (line_count - 1))

        # Y축 좌표 보정 (수직 중앙 정렬)
        anchor_y = text_obj.transform.anchor.y
        corrected_y = raw_y - (total_block_height * anchor_y)

        font_path = self._get_font_path(getattr(text_obj.font, 'family', 'NanumGothicBold'))

        # [Text Animation] 키네틱 타이포그래피 적용 (CPU 부하 최소화)
        # 1. Fade In (0.5초간 투명도 0 -> 1)
        alpha_expr = "if(lt(t,0.5),t/0.5,1)"
        
        # 2. Slide Up (1초간 아래에서 위로 30px 이동)
        # corrected_y는 최종 위치이므로, 초기에는 +30 픽셀 아래에 있다가 0으로 수렴
        y_expr = f"{corrected_y} + if(lt(t,1),(1-t)*30,0)"

        # drawtext 인자 구성 (문제가 된 align 제거)
        drawtext_args = {
            'text': content,
            'fontfile': font_path,
            'fontsize': font_size,
            'fontcolor': hex_to_ffmpeg_color(text_obj.color),
            'x': raw_x,
            'y': y_expr, # 수식 적용
            'alpha': alpha_expr, # 투명도 수식 적용
            'line_spacing': line_spacing,
            'fix_bounds': True
        }
        
        if hasattr(text_obj, 'stroke') and text_obj.stroke.enabled:
            drawtext_args['borderw'] = text_obj.stroke.width
            drawtext_args['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        return stream.drawtext(**drawtext_args)

    def _wrap_text(self, text: str, font_size: int, max_width: float) -> str:
        """
        [Smart Text Wrapping]
        FFmpeg 렌더링 전에 텍스트 폭을 예측하여 자동 줄바꿈을 수행합니다.
        - 한글: 1.0em
        - 영문/숫자: 0.55em
        - 공백: 0.25em
        """
        wrapped_lines = []
        
        for line in text.split('\n'):
            current_line = ""
            current_width = 0
            
            words = line.split(' ') # 공백 기준으로 단어 분리
            
            for i, word in enumerate(words):
                # 단어 폭 예측 계산
                word_width = 0
                for char in word:
                    if ord(char) > 127: # 한글 및 멀티바이트 문자
                        word_width += font_size * 1.0
                    else: # ASCII (영문, 숫자)
                        word_width += font_size * 0.55
                
                # 공백 폭 추가 (마지막 단어 제외)
                space_width = (font_size * 0.25) if i < len(words) - 1 else 0
                
                # 줄바꿈 판정
                if current_width + word_width > max_width:
                    if current_line: # 기존 라인이 있으면 저장
                        wrapped_lines.append(current_line)
                    current_line = word
                    current_width = word_width + space_width
                else:
                    if current_line:
                        current_line += " " + word
                    else:
                        current_line = word
                    current_width += word_width + space_width
            
            if current_line:
                wrapped_lines.append(current_line)
                
        return '\n'.join(wrapped_lines)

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
            
            # [Debug Log] 오디오 상세 정보 출력
            self.logger.info(f"🎤 [Audio-Probe] 음성 파일 감지: {os.path.basename(voice_path)}")
            self.logger.info(f"   ℹ️ Duration: {voice_duration:.2f}s | Streams: {len(probe['streams'])}")
            
            actual_duration = voice_duration + trans_dur
            delay_ms = int(half_trans * 1000)
            
            self.logger.debug(f"   🔧 Filter: adelay={delay_ms}|{delay_ms}, apad={actual_duration:.2f}s")
            
            audio = (
                ffmpeg.input(voice_path)
                .filter('aformat', channel_layouts='stereo') # [Fix] Mono 입력 시 adelay 오류 방지 (강제 Stereo 변환)
                .filter('adelay', f"{delay_ms}|{delay_ms}")
                .filter('apad', whole_dur=actual_duration)
            )
        else:
            self.logger.warning(f"🔇 [Audio-Fallback] 음성 파일 없음. 무음(Silence) 처리. (Target: {fallback_dur}s)")
            actual_duration = max(fallback_dur, 3.0)
            audio = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=actual_duration)
        return actual_duration, audio

    def _execute_ffmpeg(self, v_stream, a_stream, output_path, duration):
        """
        [FFmpeg 실행 파이프라인]
        t3.small 인스턴스의 자원을 고려하여 인코딩 옵션을 튜닝했습니다.
        
        * 옵션 설명:
        - threads=1: 멀티 쓰레딩 오버헤드 제거 및 메모리 사용량 예측 가능성 확보.
        - preset=superfast: 압축 효율을 희생하고 인코딩 속도를 극대화.
        - crf=23: 시각적으로 손실 없는 수준의 화질 유지.
        - pix_fmt=yuv420p: 모든 플레이어 및 브라우저 호환성 보장.
        """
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

    def _apply_image_fit(self, stream, image_layer, duration):
        fit = getattr(image_layer, 'fit', 'cover')
        
        # [Ken Burns] 메모리 효율적인 Scale + Crop 애니메이션 효과
        if fit == 'cover' and duration > 0:
             w = self.CANVAS_W
             h = self.CANVAS_H
             
             # 영상 시간(t)에 따라 Crop 영역 이동
             # Zoom 효과: 1.2배(여유분) -> Crop
             # x: (iw-w)/2 (중앙)
             # y: (ih-h)/2 + (t/duration)*(ih-h)*0.2 (중앙에서 아래로 20% 이동)
             stream = (stream
                 .filter('scale', w=f"{w}*1.2", h=f"{h}*1.2", force_original_aspect_ratio='increase')
                 .filter('crop', w=w, h=h, 
                         x=f"(iw-{w})/2", 
                         y=f"(ih-{h})/2 + (t/{duration})*(ih-{h})*0.2")
             )
        else:
            # Contain 모드: 줌 효과 없음
            stream = (stream
                      .filter('scale', w=self.CANVAS_W, h=self.CANVAS_H, force_original_aspect_ratio='decrease')
                      .filter('pad', self.CANVAS_W, self.CANVAS_H, '(ow-iw)/2', '(oh-ih)/2', color='black'))
        
        return stream.filter('setsar', 1).filter('format', self.DEFAULT_PIX_FMT)
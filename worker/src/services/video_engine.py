import ffmpeg
import os
import hashlib
import logging
import subprocess
import glob
from typing import Optional, Tuple
from src.dtos import Scene
from src.config import config
from src.utils.transform import calculate_bbox_position, hex_to_ffmpeg_color
from src.logger import get_logger
from src.exceptions import RenderingError, ErrorCode, WorkerError



class VideoEngine:
    """
    영상 렌더링 엔진
    FFmpeg를 사용하여 개별 Scene을 영상 파일(.mp4)로 변환합니다.
    EC2 t3.small 환경에 맞춰 리소스 사용을 최적화했습니다.
    """

    # 표준 규격 (1080x1920 세로형 영상)
    CANVAS_W = 1080
    CANVAS_H = 1920
    DEFAULT_FPS = 30
    DEFAULT_PIX_FMT = 'yuv420p'



    def __init__(self, work_dir: str, task_id: str):
        self.work_dir = work_dir
        self.task_id = task_id
        self.logger = get_logger(__name__, job_id=task_id)
        if not os.path.exists(work_dir):
            os.makedirs(work_dir, exist_ok=True)

    def render_scene(self, scene: Scene, image_path: Optional[str], video_path: Optional[str] = None, voice_path: Optional[str] = None, sfx_path: Optional[str] = None, scene_index: int = 0, voice_volume: float = 1.0) -> str:
        """개별 씬을 고정된 파일명(scene_{id}.mp4)으로 렌더링합니다."""
        output_filename = f"scene_{scene.sceneId}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        # 이미지 또는 비디오 리소스 필수 확인
        if not image_path and not video_path:
             raise FileNotFoundError(f"씬 {scene.sceneId}: 이미지 또는 비디오 리소스가 없습니다.")

        try:
            # 1. 트랜지션 및 오디오 타임라인 준비
            is_none = scene.transition.type == 'none' if scene.transition else True
            trans_dur = 0.0 if is_none else (scene.transition.duration or 0.5)
            
            # 미구현 기능 경고
            if scene.transition and scene.transition.easing:
                 self.logger.warning(f"⚠️ [VideoEngine] Transition Easing '{scene.transition.easing}'은 아직 지원되지 않습니다. (Default Linear 적용)")
            
            half_trans = trans_dur / 2

            actual_duration, audio_stream = self._prepare_audio(voice_path, sfx_path, video_path, scene, trans_dur, half_trans, scene.duration, voice_volume)

            # 2. 비디오 스트림 구성 (Video or Image)
            if video_path and scene.video:
                video_stream = self._prepare_video_layer(video_path, scene.video, actual_duration)
            else:
                # Image Fallback
                video_stream = ffmpeg.input(image_path, loop=1, t=actual_duration)
                video_stream = self._apply_image_fit(video_stream, scene.image, actual_duration)
            
            # 3. 개행 지원 자막 오버레이 적용
            if scene.text and scene.text.visible:
                video_stream = self._apply_text_overlay(video_stream, scene.text)

            # 4. 최종 인코딩 실행
            self.logger.info(f"🎬 [VideoEngine] 씬 {scene.sceneId} 렌더링 시작 ({actual_duration:.3f}s)")
            self._execute_ffmpeg(video_stream, audio_stream, output_path, actual_duration, scene_index=scene_index)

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
        자막 렌더링 (개행 및 정렬 지원)
        """
        # 텍스트 전처리 (윈도우 개행 및 커스텀 마커 처리)
        # 1. 윈도우 개행(\r) 제거
        # 2. 프론트엔드 커스텀 개행 문자('|||')를 표준 개행(\n)으로 변환
        raw_content = text_obj.content.replace('\r', '').replace('|||', '\n')
        
        # 박스 폭 기반 자동 줄바꿈
        # 프론트에서 넘어온 width가 유효하면 그 값을, 아니면 캔버스(1080) 전체를 사용
        # [BugFix] width가 0이면 좌표계산(transform.py)과 동일하게 1080을 기준으로 잡아야 중앙 정렬 수식이 맞음
        width_val = float(text_obj.transform.width) * float(text_obj.transform.scaleX)
        box_w = width_val if width_val > 0 else self.CANVAS_W
        
        box_h = float(text_obj.transform.height) * float(text_obj.transform.scaleY)
        
        # max_width는 줄바꿈 기준
        max_width = box_w if box_w > 0 else (self.CANVAS_W * 0.8)
        content = self._wrap_text(raw_content, text_obj.font.size, max_width)

        font_path = self._get_font_path(getattr(text_obj.font, 'family', 'NanumGothicBold'))
        font_size = text_obj.font.size
        line_spacing = font_size * 0.2

        # 박스 기준 정렬 및 좌표 계산
        raw_x, raw_y = calculate_bbox_position(text_obj.transform.model_dump())
        
        # [좌표 계산 정밀화]
        # FFmpeg의 'text_align' 옵션은 폰트/버전마다 동작이 미묘하게 다르고,
        # 우리가 계산한 x좌표(Box Left)와 충돌할 수 있으므로 제거합니다.
        # 대신 Python 레벨에서 "텍스트 시작점(Left X)"을 직접 계산하여 주입합니다.
        
        # 정렬 기준 판단 (기본값: Center)
        # payload의 alignment: "left", "right", "center", "bottom", "top" 등 혼합 가능
        text_align_mode = 'center' 
        val_lower = text_obj.alignment.lower()
        
        if 'left' in val_lower:
            text_align_mode = 'left'
        elif 'right' in val_lower:
            text_align_mode = 'right'

        # X 좌표 수식 (텍스트 시작점 계산)
        # drawtext 필터는 주어진 x,y 좌표부터 글자를 그리기 시작합니다. (Left-Align 기준)
        # 따라서 정렬 모드에 따라 "시작점" 위치를 직접 밀어주어야 합니다.
        # tw (Text Width), th (Text Height)변수는 FFmpeg 내부 변수입니다.

        if text_align_mode == 'center':
            # Center: Box좌상단 + (박스폭 - 텍스트폭)/2
            # 텍스트가 박스 정중앙에 오도록 시작점을 이동
            x_expr = f"{raw_x} + ({box_w} - tw) / 2"
            
        elif text_align_mode == 'right':
            # Right: Box좌상단 + 박스폭 - 텍스트폭
            # 텍스트 끝이 박스 오른쪽 끝에 닿도록 시작점을 이동 (우측 정렬)
            x_expr = f"{raw_x} + {box_w} - tw"
            
        else: # left
            # Left: Box좌상단 그대로 사용 (기본값)
            x_expr = f"{raw_x}"

        # Y 좌표 수식 (박스 내부 수직 정렬 + 애니메이션)
        # 기본 위치: Box좌상단 + (박스높이 - 텍스트높이)/2
        
        # [BugFix] 박스 높이(box_h)가 0인 경우 (Payload 누락 등)
        # 기존 로직: raw_y + 0 - th -> 중심점보다 텍스트 높이만큼 위로 올라가버림
        # 수정 로직: 높이가 0이면 수직 정렬 계산을 포기하고 raw_y(Top)를 그대로 사용하여 
        #           최소한 "위로 튀지는 않게" 방어합니다.
        
        safe_box_h = box_h if box_h > 0 else 0
        
        if safe_box_h == 0:
             # 높이 정보가 없으면 정렬 불가 -> 그냥 Y좌표(Top) 사용
             base_y_expr = f"{raw_y}"
        elif 'bottom' in val_lower:
             # Bottom Align: Box좌상단 + 박스높이 - 텍스트높이
             base_y_expr = f"{raw_y} + {safe_box_h} - th"
        elif 'top' in val_lower:
             # Top Align: Box좌상단
             base_y_expr = f"{raw_y}"
        else:
             # Center Align (Default)
             base_y_expr = f"{raw_y} + ({safe_box_h} - th) / 2"
        
        # [Animation Removed] 사용자 요청으로 애니메이션(Slide Up/Fade In) 제거
        # 정적인 자막으로 고정 출력
        y_expr = f"{base_y_expr}"

        drawtext_args = {
            'text': content,
            'fontfile': font_path,
            'fontsize': font_size,
            'fontcolor': hex_to_ffmpeg_color(text_obj.color),
            'x': x_expr,
            'y': y_expr,
            'alpha': '1', # 투명도 없음 (항상 보임)
            'line_spacing': line_spacing,
            'fix_bounds': True
            # 'text_align': text_align (제거됨: Python 직접 계산 방식 적용)
        }
        
        if hasattr(text_obj, 'stroke') and text_obj.stroke.enabled:
            drawtext_args['borderw'] = text_obj.stroke.width
            drawtext_args['bordercolor'] = hex_to_ffmpeg_color(text_obj.stroke.color)
            
        # 텍스트 장식 미구현 경고
        if text_obj.decoration:
            if text_obj.decoration.underline or text_obj.decoration.italic:
                 self.logger.warning(f"⚠️ [VideoEngine] 텍스트 장식(Underline/Italic)은 현재 지원되지 않습니다: {text_obj.decoration}")

        return stream.drawtext(**drawtext_args)

    def _wrap_text(self, text: str, font_size: int, max_width: float) -> str:
        """
        자동 줄바꿈 (Smart Text Wrapping)
        렌더링 전 텍스트 폭을 예측하여 줄바꿈 문자를 삽입합니다.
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
                        # [Optimized] 1.0은 너무 보수적임 -> 0.9로 완화하여 꽉 찬 레이아웃(1080px) 허용
                        word_width += font_size * 0.9
                    else: # ASCII (영문, 숫자)
                        word_width += font_size * 0.55
                
                # 공백 폭 추가 (마지막 단어 제외)
                # [Optimized] 0.25 -> 0.3으로 현실화 (한글 완화와 밸런스 조정)
                space_width = (font_size * 0.3) if i < len(words) - 1 else 0
                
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

    def _prepare_video_layer(self, video_path: str, video_layer, duration: float):
        """
        비디오 처리 파이프라인
        Trim -> Loop -> Scale/Crop -> Format
        """
        # 1. Input & Trim
        trim_start = video_layer.trimStart
        trim_end = video_layer.trimEnd
        
        # [Hybrid Seeking 최적화]
        # 1. Fast Seek (Input Option): 키프레임 단위로 빠르게 근처까지 이동 (속도 최적화)
        # 2. Filter Trim: 디코딩 후 프레임 단위로 정확하게 자름 (정확도 보장)
        
        # 안전 마진(Buffer): 3초 (Keyframe 간격이 넓은 영상 대비)
        seek_buffer = 3.0
        
        if trim_start > seek_buffer:
            input_seek = trim_start - seek_buffer
            filter_start = seek_buffer # 이미 input_seek만큼 왔으므로, 필터에선 buffer만큼만 더 가면 됨
        else:
            input_seek = 0.0
            filter_start = trim_start

        # [1] Input Seek 적용 (빠른 이동)
        stream = ffmpeg.input(video_path, ss=input_seek)
        
        # [2] Filter Trim 적용 (정밀 컷)
        # setpts=PTS-STARTPTS 필수: 잘린 시점을 0초로 리셋하여 싱크 맞춤
        # duration이 있으면 end 대신 duration으로 자르는게 더 명확함 (Input에서 ss로 이동했으므로 전체 시간축이 변함)
        
        if trim_end:
            # 잘라낼 길이(Duration) = (끝 - 시작)
            clip_duration = trim_end - trim_start
            stream = stream.trim(start=filter_start, duration=clip_duration)
        else:
            # 끝지점 없으면 시작부터 끝까지
            stream = stream.trim(start=filter_start)
            
        stream = stream.setpts('PTS-STARTPTS')
        
        # 2. Loop (if needed)
        # 씬 길이보다 비디오가 짧고 loop=True인 경우
        # 하지만 Stream Loop는 concat이 아니면 어려움. 
        # ffmpeg-python에서 loop 필터 사용: loop=loop_count:size=max_frames:start=0
        if video_layer.loop:
            # -1 means infinite loop. size는 버퍼 크기인데 비디오가 길면 문제될 수 있음.
            # 하지만 숏폼(15초) 내외이므로 큰 문제 없음.
            stream = stream.filter('loop', loop=-1, size=32767, start=0)
            
        # 3. Scale & Crop (Fit)
        w = self.CANVAS_W
        h = self.CANVAS_H
        fit = video_layer.fit
        
        if fit == 'cover':
            # force_original_aspect_ratio=increase -> 더 긴 쪽을 맞춤
            stream = stream.filter('scale', w=w, h=h, force_original_aspect_ratio='increase')
            stream = stream.filter('crop', w=w, h=h) # 중앙 크롭
        else: # contain
            stream = stream.filter('scale', w=w, h=h, force_original_aspect_ratio='decrease')
            stream = stream.filter('pad', w, h, '(ow-iw)/2', '(oh-ih)/2', color='black')

        # 4. Final Cut (씬 길이만큼)
        stream = stream.trim(duration=duration)
        
        return stream.filter('setsar', 1).filter('format', self.DEFAULT_PIX_FMT)

    def _prepare_audio(self, voice_path: Optional[str], sfx_path: Optional[str], video_path: Optional[str],
                      scene: Scene, trans_dur: float, half_trans: float, fallback_dur: float, voice_volume: float = 1.0):
        """
        오디오 믹싱
        Video Audio + Voice + SFX
        """
        
        # 1. 오디오 스트림 수집
        inputs = []
        max_duration = 0.0
        
        # [A] 비디오 원본 오디오 (Video Audio)
        if video_path and scene.video and not scene.video.mute:
             # 비디오 processing과 동일하게 trim/loop 적용 필요
             # 하지만 audio loop는 복잡하므로, 일단 loop=False 가정하거나
             # 'aloop' 필터 적용. (비디오랑 싱크 맞추기 위해 동일한 로직 적용)
             
             try:
                 stream = ffmpeg.input(video_path)
                 # Trim
                 trim_start = scene.video.trimStart
                 trim_end = scene.video.trimEnd
                 stream = stream.audio.filter('atrim', start=trim_start, end=trim_end if trim_end else 9999)
                 stream = stream.filter('asetpts', 'PTS-STARTPTS')
                 
                 # Loop
                 if scene.video.loop:
                      stream = stream.filter('aloop', loop=-1, size=2e9, start=0) # size limit 주의
                 
                 # Volume? (DTO에 없지만 원본 100% 가정)
                 
                 self.logger.info(f"📹 [Audio] 비디오 오디오 포함: {os.path.basename(video_path)}")
                 inputs.append(stream)
                 # 비디오 오디오 길이는 scene.duration을 따라간다고 가정 (Loop때문에)
                 max_duration = max(max_duration, scene.duration)
                 
             except Exception as e:
                 self.logger.warning(f"⚠️ [Audio] 비디오 오디오 추출 실패: {e}")

        # [B] 나레이션 (Voice) 처리
        voice_duration = 0.0
        if voice_path and os.path.exists(voice_path):
            probe = ffmpeg.probe(voice_path)
            voice_duration = float(probe['format']['duration'])
            
            # Voice StartTime 적용 (기본 0초 + 트랜지션 오프셋)
            # 트랜지션 중간부터 시작해야 자연스러운 오버랩이 됨 (half_trans)
            voice_start = (scene.voice.startTime if scene.voice else 0.0) + half_trans
            delay_ms = int(voice_start * 1000)
            
            self.logger.info(f"🎤 [Audio] 음성(Voice): {os.path.basename(voice_path)} (시작: {voice_start:.2f}초, 길이: {voice_duration:.2f}초)")
            
            stream = (
                ffmpeg.input(voice_path)
                .filter('aformat', channel_layouts='stereo')
                .filter('adelay', f"{delay_ms}|{delay_ms}")
                .filter('volume', volume=voice_volume)
            )
            inputs.append(stream)
            max_duration = max(max_duration, voice_start + voice_duration)
            
        # [C] 효과음 (SFX) 처리
        if sfx_path and os.path.exists(sfx_path) and scene.soundEffect and scene.soundEffect.enabled:
            probe = ffmpeg.probe(sfx_path)
            sfx_duration = float(probe['format']['duration'])
            
            # SFX StartTime 적용
            sfx_start = scene.soundEffect.startTime + half_trans
            delay_ms = int(sfx_start * 1000)
            vol = scene.soundEffect.volume
            
            self.logger.info(f"🔔 [Audio] 효과음(SFX): {os.path.basename(sfx_path)} (시작: {sfx_start:.2f}초, 볼륨: {vol})")
            
            stream = (
                ffmpeg.input(sfx_path)
                .filter('aformat', channel_layouts='stereo')
                .filter('adelay', f"{delay_ms}|{delay_ms}")
                .filter('volume', volume=vol)
            )
            inputs.append(stream)
            max_duration = max(max_duration, sfx_start + sfx_duration)
            
        # [D] 최종 합성 (Mixin)
        if not inputs:
            # 오디오가 없는 경우 무음 처리
            self.logger.warning(f"🔇 [Audio] 소스 없음. 무음 처리 (Target: {fallback_dur}s)")
            actual_duration = max(fallback_dur, 3.0)
            audio = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=actual_duration)
        else:
            # 입력이 하나면 그대로 사용, 여러 개면 믹싱
            if len(inputs) == 1:
                mixed = inputs[0]
            else:
                # duration='longest' -> 가장 긴 오디오 끝까지 유지
                # weights -> 각 오디오 채널의 볼륨 가중치 (여기선 이미 volume 필터 썼으므로 1:1)
                bs_args = '1 ' * len(inputs)
                mixed = ffmpeg.filter(inputs, 'amix', inputs=len(inputs), duration='longest', weights=bs_args.strip())
            
            # 타임라인 패딩 (트랜지션 꼬리 부분까지 확보)
            # 실제 씬 지속 시간과 오디오 길이 중 긴 것을 선택하되 최소한의 안전 길이 보장
            req_dur = scene.duration + trans_dur
             # 만약 오디오가 씬보다 길면? -> 오디오 길이에 맞춰 씬을 늘려야 함 (Caller에서 처리)
             # 여기서는 오디오 스트림 자체를 패딩하는 역할만 수행
             
            # [Logic] 실제 오디오의 끝나는 지점 vs 요청된 씬 길이
            # 오디오가 씬보다 길면 짤리지 않게 오디오 길이를 사용하도록 리턴값 조정
            actual_duration = max(req_dur, max_duration)
            
            # apad로 끝부분 무음 채우기 (전체 길이 맞춤)
            audio = mixed.filter('apad', whole_dur=actual_duration)

        return actual_duration, audio

    def _execute_ffmpeg(self, v_stream, a_stream, output_path, duration, scene_index: int = 0):
        """
        FFmpeg 실행 파이프라인
        Python(Generator) -> Pipe(NUT) -> FFmpeg(Encoder) 구조로 안정적인 스트리밍을 보장합니다.
        """
        import shutil

        # ---------------------------------------------------------
        # Step 0. 환경 진단 (Debug)
        # ---------------------------------------------------------
        try:
            version_out = subprocess.check_output(['ffmpeg', '-version'], stderr=subprocess.STDOUT).decode()
            self.logger.info(f"🧪 [FFmpeg Version] {version_out.splitlines()[0]}")
            
            # Check NVENC Help
            # help_out = subprocess.check_output(['ffmpeg', '-h', 'encoder=h264_nvenc'], stderr=subprocess.STDOUT).decode()
            # self.logger.debug(f"📜 [NVENC Help] {help_out}")
        except Exception:
            self.logger.warning("⚠️ FFmpeg 버전 확인 실패 (무시됨)")

        # ---------------------------------------------------------
        # Step 2. 인코더 프로세스 (Consumer)
        # ---------------------------------------------------------
        base_args = ['ffmpeg', '-y', '-hide_banner', '-loglevel', 'warning']
        
        # Input from Pipe (NUT format)
        input_args = ['-f', 'nut', '-i', 'pipe:0'] 

        if config.USE_GPU_ACCELERATION:
            gpu_id = self._get_gpu_id(self.task_id, scene_index=scene_index)
            self.logger.info(f"🚀 [GPU] NVENC 가속 활성화 (GPU #{gpu_id}, Scene: {scene_index})")
            
            custom_env = os.environ.copy()
            custom_env["CUDA_VISIBLE_DEVICES"] = str(gpu_id)
            
            # NVENC Specific Options (Safe Fallback + High Quality)
            # [Fix] 스트림 지정자 바인딩 (:v) 적용으로 글로벌 옵션 오류 방지
            # 폰트 깨짐 해결을 위해 hevc_nvenc(H.265) 사용
            enc_args = [
                '-c:v', 'hevc_nvenc',
                '-tag:v', 'hvc1',       # Apple/QuickTime 호환성 태그
                '-profile:v', 'main',
                '-level:v', '5.1',

                # Preset: Configurable (Default p5)
                '-preset', config.GPU_PRESET,

                # Constant Quality: Configurable (Default 24)
                '-cq', str(config.NVENC_CQ_TARGET),
                '-qmin', str(config.NVENC_CQ_TARGET - 4), 
                '-qmax', str(config.NVENC_CQ_TARGET + 4),

                # bitrate 제한 해제 → CQ가 자유롭게 동작 (필수!)
                '-b:v', '0',

                # 피크 제어 (파일 폭발 방지, 대부분 10~15M 정도면 1080p 숏폼 충분)
                '-maxrate:v', '12M',
                '-bufsize:v', '24M',

                # 품질 향상 필수 옵션들 (6.1.1에서 대부분 지원됨)
                '-rc-lookahead', '16',         # 20 대신 16으로 낮춰 안정성 ↑ (GPU 부하 ↓)
                '-spatial-aq', '1',
                '-temporal-aq', '1',           # fade-in/slide-up 텍스트에 특히 효과적 (지원 안 되면 warning만)
                '-b_ref_mode', 'middle',       # 또는 1 (middle이 보통 더 좋음)
                '-bf', '3',                    # B-frames 3개

                # Audio 그대로
                '-c:a', 'aac',
                '-b:a', '128k'
            ]

        else:
            self.logger.info("💻 [CPU] libx264 모드 실행")
            custom_env = os.environ.copy()
            enc_args = [
                '-c:v', 'libx264',
                '-preset', 'superfast',
                '-crf', '23',
                '-threads', '1',
                '-c:a', 'aac'
            ]

        # Final Command Construction
        cmd_args = base_args + input_args + enc_args + [output_path]
        
        # [Debug Logger] 실행 명령어 및 환경 변수 상세 출력
        self.logger.info("============== [FFmpeg Execution Info] ==============")
        self.logger.info(f"👉 Command:\n{' '.join(cmd_args)}")
        self.logger.info(f"👉 Environment (CUDA): {custom_env.get('CUDA_VISIBLE_DEVICES', 'Not Set')}")
        self.logger.info("=====================================================")

        try:
            # Stats Logging (GPU Usage)
            if config.USE_GPU_ACCELERATION:
                try:
                    gpu_stat = subprocess.check_output(['nvidia-smi', '--query-gpu=utilization.gpu,memory.used', '--format=csv,noheader,nounits', '-i', str(gpu_id)])
                    self.logger.info(f"📊 [GPU #{gpu_id} Stat] {gpu_stat.decode().strip()}")
                except Exception:
                    pass

            # Start Encoder (Waiting for input on stdin)
            self.logger.debug(f"⚙️ [Encoder Process] 시작 (PID 대기중...)")
            encoder_process = subprocess.Popen(
                cmd_args,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                env=custom_env
            )
            self.logger.info(f"⚙️ [Encoder Process] Running... (PID: {encoder_process.pid})")
            
            # ---------------------------------------------------------
            # Step 1. 필터 그래프 생성 (Producer)
            # ---------------------------------------------------------
            # Complex Filter Graph를 NUT 포맷으로 렌더링하여 Pipe로 방출
            source_stream = ffmpeg.output(v_stream, a_stream, 'pipe:', format='nut')
            
            # ffmpeg-python의 run_async를 사용하여 생성기 실행
            self.logger.debug("🌊 [Pipeline] Filter Graph 생성기 시작...")
            source_process = source_stream.run_async(pipe_stdout=True, pipe_stderr=True)
            self.logger.debug(f"🌊 [Pipeline] Generator Running... (PID: {source_process.pid})")
            
            # ---------------------------------------------------------
            # Pipe Forwarding (Source stdout -> Encoder stdin)
            # ---------------------------------------------------------
            # Python이 중간 브로커 역할을 수행 (Buffer Copy)
            try:
                self.logger.debug("🔄 [Pipeline] 스트림 중계 시작 (Source -> Encoder)")
                # 1MB chunk size for higher throughput (optimized)
                shutil.copyfileobj(source_process.stdout, encoder_process.stdin, length=1024*1024)
                self.logger.debug("✅ [Pipeline] 스트림 중계 완료 (EOF 도달)")
            except (BrokenPipeError, OSError) as e:
                self.logger.warning(f"🔌 [Pipeline] Pipe 조기 종료: {e} (Encoder가 입력을 중단했거나 완료함)")
            
            # CRITICAL FIX: Do NOT close encoder_process.stdin manually.
            # communicate() handles closing safely. Early close causes 'flush of closed file' error.
            
            # Close Source Output (We are done reading)
            source_process.stdout.close()
            
            # Wait for completion & Capture Logs
            # Encoder가 스스로 stdin을 닫고 종료할 때까지 대기
            # Dynamic Timeout: max(duration * 2, 60s)
            timeout_val = max(duration * 2, 60)
            self.logger.debug(f"⏳ [Encoder] 종료 대기 중 (Timeout: {timeout_val}s)...")
            
            try:
                _, enc_stderr = encoder_process.communicate(timeout=timeout_val)
            except subprocess.TimeoutExpired:
                 self.logger.error(f"❌ [Encoder] 타임아웃 발생 ({timeout_val}s) - 프로세스 강제 종료")
                 encoder_process.kill()
                 _, enc_stderr = encoder_process.communicate()

            self.logger.debug("⏳ [Generator] 종료 대기 중...")
            _, src_stderr = source_process.communicate()
            
            if encoder_process.returncode != 0:
                error_log = enc_stderr.decode('utf-8') if enc_stderr else "No Stderr"
                
                # [Smart Retry] OOM(137) 또는 강제 종료(-9) 감지
                # 137 = 128 + 9 (SIGKILL)
                is_oom = encoder_process.returncode in [-9, 137]
                
                if is_oom:
                     self.logger.warning(f"⚠️ [Encoder] OOM(Out Of Memory) 또는 강제 종료 감지 (Code: {encoder_process.returncode}) -> 재시도 예약")

                self.logger.error(f"❌ [Encoder Failed] Return Code: {encoder_process.returncode}")
                self.logger.error("🛑 [Encoder Stderr Log] -----------------------")
                for line in error_log.splitlines()[-20:]: # 마지막 20줄만
                    self.logger.error(f"   {line}")
                self.logger.error("-----------------------------------------------")
                
                raise RenderingError("인코딩 프로세스 실패", details={"stderr": error_log}, retryable=is_oom)
                
            if source_process.returncode != 0:
                error_log = src_stderr.decode('utf-8') if src_stderr else "No Stderr"
                self.logger.error(f"❌ [Generator Failed] Return Code: {source_process.returncode}")
                self.logger.error("🛑 [Generator Stderr Log] ---------------------")
                for line in error_log.splitlines()[-20:]:
                    self.logger.error(f"   {line}")
                self.logger.error("-----------------------------------------------")
                raise RenderingError("영상 생성(필터) 프로세스 실패", details={"stderr": error_log})

            self.logger.info(f"✨ [Success] FFmpeg 파이프라인 완료 (PID: {encoder_process.pid})")

        except OSError as e:
            self.logger.error(f"❌ [System Error] 프로세스 실행 불가: {e}", exc_info=True)
            raise WorkerError("FFmpeg 프로세스 실행 실패")

    def _get_gpu_id(self, task_id: str, scene_index: int = 0) -> int:
        """
        멀티 GPU 로드 밸런싱
        Task ID와 Scene Index 해시를 통해 작업을 분산합니다.
        """
        if not task_id:
             return 0
             
        # MD5 Hash (TaskID + SceneIdx) -> Int
        seed = f"{task_id}_scene_{scene_index}"
        hash_val = int(hashlib.md5(seed.encode()).hexdigest(), 16)
        gpu_count = config.GPU_DEVICE_COUNT if config.GPU_DEVICE_COUNT > 0 else 1
        
        selected_gpu = hash_val % gpu_count
        return selected_gpu

    def _apply_image_fit(self, stream, image_layer, duration):
        fit = getattr(image_layer, 'fit', 'cover')
        
        # Scale + Crop 애니메이션 효과 (Ken Burns)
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
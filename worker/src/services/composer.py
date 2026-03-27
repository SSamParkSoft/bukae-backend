import ffmpeg
import os
import hashlib
import re
from typing import List, Tuple, Optional

from src.dtos import Scene
from src.config import config
from src.logger import get_logger
from src.exceptions import CompositionError, InvalidPayloadError

# [Strategy Pattern]
from src.services.strategies.cpu import CpuStrategy
from src.services.strategies.gpu import GpuStrategy


class Composer:
    """
    [영상 합성 서비스]
    
    개별 렌더링된 씬(Scene) 클립들을 결합하여 최종 영상을 생성합니다.
    단순 연결(Concat)뿐만 아니라 트랜지션, 오디오 덕킹, 배속, 워터마크 등
    후처리(Post-Processing) 로직을 담당합니다.
    """

    def __init__(self, work_dir: str, task_id: str, target_fps: int = 30, output_format: str = "mp4", codec: str | None = None, bitrate: str | None = None):
        self.work_dir = os.fspath(work_dir)
        self.target_fps = target_fps
        self.output_format = self._normalize_output_format(output_format)
        self.codec = codec
        self.bitrate = bitrate
        self.logger = get_logger(__name__, job_id=task_id)
        
        # [New] Transition Manager (Manual Implementation)
        from src.services.transitions import TransitionManager
        self.transition_manager = TransitionManager()

    def concat_with_transitions(self, clip_paths: List[str], scenes: List[Scene], bgm_path: Optional[str] = None, bgm_volume: float = 0.3, playback_speed: float = 1.0) -> str:
        """
        [메인 파이프라인] 영상 합성 및 후처리 실행
        
        Args:
            clip_paths: 개별 렌더링된 mp4 파일 경로 리스트
            scenes: 씬 메타데이터 리스트 (트랜지션 정보 포함)
            bgm_path: 배경음악 파일 경로 (Nullable)
            bgm_volume: 배경음악 볼륨 (0.0 ~ 1.0)
            playback_speed: 전체 영상 배속 (0.5 ~ 4.0 권장)

        Returns:
            str: 최종 생성된 영상 파일의 절대 경로
        """
        output_path = os.path.join(self.work_dir, f"final_result.{self.output_format}")
        
        # 1. 입력 스트림 전처리 (Normalization)
        # 모든 입력 클립을 동일한 타임베이스와 오디오 포맷으로 통일해야 xfade 등에서 오류가 발생하지 않음
        v_streams, a_streams = self._normalize_input_streams(clip_paths)
        
        if not v_streams:
            raise CompositionError("합성할 입력 클립이 없습니다.")

        # 2. 씬 연결 (Stitching with Transitions)
        # 리스트의 첫 번째 클립을 시작으로 루프를 돌며 트랜지션을 적용
        v_stream, a_stream, _ = self._stitch_video_streams(v_streams, a_streams, scenes)

        # 3. 배속(Playback Speed) 적용
        # 영상(Video)과 나레이션(Voice)에만 배속을 적용하고, BGM은 원본 속도를 유지하기 위해 여기서 처리
        final_audio = a_stream 
        
        if abs(playback_speed - 1.0) > 0.01:
            v_stream, final_audio = self._apply_playback_speed(v_stream, final_audio, playback_speed)

        # 4. 워터마크 오버레이 (Post-Effect)
        # 트랜지션이나 배속에 영향을 받지 않도록 가장 나중에 덮어씌움
        v_stream = self._apply_watermark(v_stream)

        # 5. 오디오 믹싱 (Ducking)
        # 배속 처리된 나레이션 트랙에 BGM을 사이드체인 컴프레션으로 믹싱
        final_audio = self._apply_audio_ducking(final_audio, bgm_path, bgm_volume)

        # 6. 최종 인코딩 (Encoding)
        # Strategy 패턴을 사용하여 환경(GPU/CPU)에 맞는 코덱과 파라미터 로드
        if config.USE_GPU_ACCELERATION:
             gpu_id = self._get_composition_gpu_id()
             strategy = GpuStrategy(gpu_id)
             os.environ["CUDA_VISIBLE_DEVICES"] = str(gpu_id)
             os.environ["BUKAE_GPU_ID"] = str(gpu_id)
             mode_str = "GPU (h264_nvenc)"
        else:
             strategy = CpuStrategy()
             mode_str = "CPU (libx264)"

        self.logger.info(f"🚀 [Composer] 최종 인코딩 시작 ({mode_str}, Speed: {playback_speed}x)")
        output_args = strategy.get_final_output_args(codec=self.codec, bitrate=self.bitrate)

        # [Debug] 입력 파일 상태 로깅
        self._log_clip_stats(clip_paths)

        try:
            # FFmpeg 실행
            stream = ffmpeg.output(v_stream, final_audio, output_path, **output_args)
            
            # 명령어 로깅 (디버깅용)
            cmd_args = ffmpeg.compile(stream, overwrite_output=True)
            self.logger.info(f"🛠️ [FFmpeg Command]: {' '.join(cmd_args)}")

            ffmpeg.run(stream, capture_stdout=False, capture_stderr=True, overwrite_output=True)
            return output_path

        except ffmpeg.Error as e:
            err_log = e.stderr.decode('utf-8') if e.stderr else str(e)
            self.logger.error(f"❌ [Composer] 최종 합성 실패:\n{err_log}")
            raise CompositionError(
                "FFmpeg 최종 영상 합성 프로세스가 실패했습니다.", 
                details={"stderr": err_log},
                original_exception=e
            )

    def _get_composition_gpu_id(self) -> int:
        allowed_gpu_ids = config.GPU_ALLOWED_IDS or [0]
        task_hash = int(hashlib.md5(self.work_dir.encode('utf-8')).hexdigest(), 16)
        return allowed_gpu_ids[task_hash % len(allowed_gpu_ids)]

    def _normalize_output_format(self, output_format: str | None) -> str:
        normalized = (output_format or "mp4").strip().lower().lstrip(".")
        if not normalized or not re.fullmatch(r"[a-z0-9]+", normalized):
            raise InvalidPayloadError(
                "지원하지 않는 출력 포맷입니다.",
                details={"outputFormat": output_format},
            )
        return normalized

    def _normalize_input_streams(self, clip_paths: List[str]) -> Tuple[List[object], List[object]]:
        v_streams = []
        a_streams = []

        for p in clip_paths:
            inp = ffmpeg.input(p)
            v_streams.append(
                inp.video
                .filter('setsar', 1)
                .filter('settb', 'AVTB')
                .filter('fps', fps=self.target_fps, round='up')
            )
            a_streams.append(
                inp.audio
                .filter('aresample', 44100)
                .filter('aformat', channel_layouts='stereo')
            )

        return v_streams, a_streams

    def _stitch_video_streams(self, v_streams, a_streams, scenes) -> Tuple[object, object, float]:
        """
        [내부 로직] 클립 이어붙이기 (Concat vs XFade)
        
        트랜지션이 있는 경우 'xfade' 필터를 사용하고, 없는 경우 단순 'concat' 필터를 사용하여
        모든 씬을 하나의 스트림으로 연결합니다.
        """
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        total_duration = scenes[0].duration

        for i in range(1, len(v_streams)):
            next_v, next_a, curr_scene = v_streams[i], a_streams[i], scenes[i]
            
            trans_obj = getattr(curr_scene, 'transition', None)
            trans_dur = getattr(trans_obj, 'duration', 0.5) if trans_obj and trans_obj.type != 'none' else 0.0
            
            if trans_dur > 0:
                # [SafeGuard] 트랜지션 길이 자동 보정
                # 트랜지션 시간은 (누적 영상 길이)와 (현재 씬 길이) 중 짧은 쪽보다 작아야 함 (0.1초 마진)
                max_allowed = min(total_duration, curr_scene.duration) - 0.1
                if max_allowed < 0: max_allowed = 0
                
                if trans_dur > max_allowed:
                    self.logger.warning(f"⚠️ [Composer] 트랜지션 길이 조정: {trans_dur:.2f}s -> {max_allowed:.2f}s (오류 방지)")
                    trans_dur = max_allowed
                
                if trans_dur < 0.1:
                    # 트랜지션 하기에 너무 짧으면 단순 연결로 전환
                    offset = total_duration
                    trans_dur = 0
                else:
                    offset = total_duration - trans_dur
                
                if trans_dur > 0:
                    # [Modified] Manual Transition Check
                    # 고품질(Manual) 트랜지션이 필요한지 먼저 확인하고, 없으면 기존 XFade 사용
                    manual_stream = self.transition_manager.apply_custom_transition(
                        v_stream, next_v, trans_obj, trans_dur, offset
                    )
                    
                    if manual_stream:
                        v_stream = manual_stream
                    else:
                        # Standard XFade
                        trans_name = self._get_ffmpeg_transition(trans_obj)
                        v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', transition=trans_name, duration=trans_dur, offset=offset)

                    # Audio: Acrossfade (오디오는 기존 유지)
                    a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', d=trans_dur, c1='tri', c2='tri')
                    
                    total_duration = offset + curr_scene.duration
                else:
                    # Fallback Concat (No Transition)
                    joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                    v_stream, a_stream = joined[0], joined[1]
                    total_duration += curr_scene.duration
            else:
                # 트랜지션 없음: 단순 Concat이 훨씬 빠르고 안정적
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream, a_stream = joined[0], joined[1]
                total_duration += curr_scene.duration
        
        return v_stream, a_stream, total_duration

    def _apply_playback_speed(self, v_stream, a_stream, speed: float):
        """
        [배속 처리]
        Video: setpts 필터 (Timestamp 조정하여 재생 속도 변경)
        Audio: atempo 필터 (Pitch 유지하며 속도 변경)
        """
        if speed < 0.5 or speed > 4.0:
            self.logger.warning(f"⚠️ [Speed] {speed:.2f}x 배속은 권장 범위를 벗어납니다. (Audio Artifact 가능성 있음)")
        
        self.logger.info(f"⏩ [Speed] 배속 적용: x{speed:.2f}")
        
        # 1. Video Speed Control
        # setpts=PTS/SPEED
        # target_fps: 배속 시 프레임이 비거나 넘치는 것을 방지하기 위해 FPS 재조정 (필수)
        v_stream = v_stream.filter('setpts', f"PTS/{speed}").filter('fps', fps=self.target_fps, round='up')
        
        # 2. Audio Speed Control
        # atempo 필터는 0.5 ~ 2.0 사이만 지원하므로, 범위를 벗어나면 체이닝(Chaining) 필요
        speed_temp = speed
        final_audio = a_stream
        
        # 2.0배속 초과 시 (예: 4.0x -> 2.0 * 2.0)
        while speed_temp > 2.0:
            final_audio = final_audio.filter('atempo', 2.0)
            speed_temp /= 2.0
        
        # 0.5배속 미만 시 (예: 0.25x -> 0.5 * 0.5)
        while speed_temp < 0.5:
            final_audio = final_audio.filter('atempo', 0.5)
            speed_temp *= 2.0
        
        # 나머지 잔여 배속 적용
        if abs(speed_temp - 1.0) > 0.01:
            final_audio = final_audio.filter('atempo', speed_temp)
            
        return v_stream, final_audio

    def _apply_audio_ducking(self, main_audio, bgm_path: str, bgm_volume: float = 0.3):
        """
        [오디오 덕킹 (Sidechain Compression)]
        나레이션(Main)이 나올 때 배경음악(BGM) 볼륨을 자동으로 줄입니다.
        """
        if not (bgm_path and os.path.exists(bgm_path)):
            # BGM 없으면 원본 오디오 반환
            return main_audio

        self.logger.info(f"🎵 [Audio] BGM 믹싱 (Volume: {bgm_volume}) - Sidechain 적용")
        
        # [Step 1] 트리거 신호 분리 (asplit)
        # main_audio를 두 개로 복사: [0] 트리거용, [1] 실제 믹싱용
        a_split_node = main_audio.filter_multi_output('asplit')
        voice_trigger = a_split_node[0]
        voice_main = a_split_node[1]
        
        # [Step 2] BGM 전처리
        # Loop 적용 & 포맷 통일 & 기본 볼륨 적용
        bgm_node = (
            ffmpeg.input(bgm_path, stream_loop=-1)
            .audio
            .filter('aresample', 44100)
            .filter('aformat', channel_layouts='stereo')
            .filter('volume', bgm_volume)
        )
        
        # [Step 3] Sidechain Compress
        # voice_trigger 신호가 threshold(0.1)를 넘으면 bgm_node를 ratio(12)만큼 압축
        ducked_bgm = ffmpeg.filter([bgm_node, voice_trigger], 'sidechaincompress', threshold=0.1, ratio=12)
        
        # [Step 4] Final Mix
        # duration='first': 영상 길이에 맞춰 BGM 자동 컷팅
        return ffmpeg.filter([voice_main, ducked_bgm], 'amix', inputs=2, duration='first', weights='1 1')

    def _apply_watermark(self, v_stream):
        """
        [워터마크 적용] 
        설정된 이미지 파일을 영상 우측 하단에 오버레이합니다. (여백 40px)
        """
        wm_path = config.WATERMARK_PATH
        if not config.ENABLE_WATERMARK or not os.path.exists(wm_path):
            return v_stream
            
        try:
            wm_input = ffmpeg.input(wm_path).filter('scale', 312, 40)
            self.logger.info(f"💧 [Watermark] 적용: {os.path.basename(wm_path)} (312x40 - Figma Adjusted)")
            # overlay 필터: x, y 좌표 표현식 사용
            return ffmpeg.overlay(v_stream, wm_input, x=47, y=47)
        except Exception as e:
            self.logger.warning(f"⚠️ [Watermark] 적용 실패 (Skip): {e}")
            return v_stream

    def _get_ffmpeg_transition(self, trans_obj) -> str:
        """
        [트랜지션 맵핑]
        프론트엔드 트랜지션 설정을 분석하여 가장 적절한 FFmpeg xfade 필터 이름을 반환합니다.
        FFmpeg 6.1 기준 지원 필터로 매핑합니다.
        """
        if not trans_obj:
            return 'fade'

        type_name = (trans_obj.type or 'none').lower()
        direction = (trans_obj.direction or 'left').lower()
        
        # 1. Zoom (확대/축소) 처리
        # FFmpeg는 zoomin만 있고 zoomout이 없음 -> Zoom Out은 dissolve로 대체
        if type_name == 'zoom':
            scale = getattr(trans_obj, 'scale', 1.2)
            if scale is not None and float(scale) < 1.0:
                return 'dissolve' # Zoom Out -> Fade로 대체
            return 'zoomin'       # Zoom In

        # 2. Glitch (글리치) 처리 -> Pixelize
        if type_name == 'glitch':
            return 'pixelize'

        # 3. Ripple (물결) 처리 -> Horizontal Blur (왜곡 느낌)
        if type_name == 'ripple':
            return 'hblur'

        # 4. Rotate (회전) -> Radial (Clock Wipe)
        # 이미 Radial로 매핑되어 있으나 명시적으로 처리
        if type_name == 'rotate':
            return 'radial'

        # 5. Blur (블러) -> HBlur
        if type_name == 'blur':
            return 'hblur'

        # 6. Wipe & Slide & Cover & Reveal (방향성 트랜지션)
        # 프론트엔드에서 wipe-left 등이 넘어오면 direction이 포함된 상태일 수 있음
        # 하지만 현재 video-export.ts 에서는 wipe가 누락되어 있음 (Backend는 준비해둠)
        if type_name in ['wipe', 'slide', 'cover', 'reveal']:
            return f"{type_name}{direction}"

        # 7. 기타 단순 매핑
        transitions = {
            'fade': 'fade',
            'zoomin': 'zoomin',
            'circle': 'circleopen',
            'pixelize': 'pixelize',
            'dissolve': 'dissolve',
            'rectcrop': 'rectcrop',
            'circlecrop': 'circlecrop',
        }
        
        return transitions.get(type_name, 'fade')

    def _log_clip_stats(self, clip_paths: List[str]):
        """입력 파일 크기 등 통계 로깅"""
        for i, p in enumerate(clip_paths):
            if os.path.exists(p):
                size_mb = os.path.getsize(p) / (1024 * 1024)
                self.logger.debug(f"   📄 Input[{i}]: {os.path.basename(p)} ({size_mb:.2f} MB)")
            else:
                self.logger.error(f"   ❌ Input[{i}] Missing: {p}")

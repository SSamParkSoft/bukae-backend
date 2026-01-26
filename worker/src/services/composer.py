import ffmpeg
import os
import logging
import subprocess
from typing import List
from src.dtos import Scene
from src.logger import get_logger
from src.exceptions import CompositionError, ErrorCode



class Composer:
    def __init__(self, work_dir: str, task_id: str):
        self.work_dir = work_dir
        self.logger = get_logger(__name__, job_id=task_id)

    def _apply_watermark(self, v_stream):
        """워터마크 오버레이 적용 (우측 하단)"""
        from src.config import config # 순환 참조 방지
        
        wm_path = config.WATERMARK_PATH
        if not config.ENABLE_WATERMARK or not os.path.exists(wm_path):
            return v_stream
            
        try:
            # 워터마크 오버레이 (우측 하단 20px 여백)
            # x = main_w - overlay_w - 20
            # y = main_h - overlay_h - 20
            wm_input = ffmpeg.input(wm_path)
            self.logger.info(f"💧 [Watermark] 워터마크 적용됨: {os.path.basename(wm_path)}")
            return ffmpeg.overlay(v_stream, wm_input, x='main_w-overlay_w-20', y='main_h-overlay_h-20')
        except Exception as e:
            self.logger.warning(f"⚠️ [Watermark] 워터마크 적용 실패 (무시됨): {e}")
            return v_stream

    def _get_ffmpeg_transition(self, type_name: str, direction: str = None) -> str:
        """씬 전환 효과 매핑"""
        type_name = (type_name or 'none').lower()
        direction = (direction or 'left').lower()
        transitions = {
            'fade': 'fade',
            'slide': f'slide{direction}',
            'wipe': f'wipe{direction}',
            'zoom': 'circleopen',   # Legacy support
            'zoomin': 'zoomin',     # Real Zoom In
            'circle': 'circleopen',
            'pixelize': 'pixelize',
            'glitch': 'pixelize',   # Fallback
            'dissolve': 'dissolve',
            'blur': 'hblur',        # Alias
            'hblur': 'hblur',
            'rectcrop': 'rectcrop',
            'circlecrop': 'circlecrop',
            # Directional Transitions
            'cover': f'cover{direction}',
            'reveal': f'reveal{direction}',
            'diag': f'diag{direction[:2]}' if direction in ['tl', 'tr', 'bl', 'br'] else 'diagtl'
        }
        return transitions.get(type_name, 'none')

    def concat_with_transitions(self, clip_paths: List[str], scenes: List[Scene], bgm_path: str = None, bgm_volume: float = 0.3, playback_speed: float = 1.0) -> str:
        """
        영상 합성 엔진
        개별 렌더링된 클립들을 하나의 완성된 영상으로 연결합니다.
        지원 기능: 트랜지션(XFade), 오디오 덕킹(Ducking), 배속 처리 등.
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        v_streams = []
        a_streams = []
        
        # 1. 입력 스트림 전처리 및 규격 정규화 (모노 44.1k 통일)
        for p in clip_paths:
            inp = ffmpeg.input(p)
            v_streams.append(
                inp.video
                .filter('setsar', 1)
                .filter('settb', 'AVTB') # [Fix] Timebase 불일치로 인한 xfade 오류 해결 (1/1000000 vs 1/15360)
            )
            a_streams.append(
                inp.audio
                .filter('aresample', 44100)
                .filter('aformat', channel_layouts='stereo') # [Fix] 모든 입력을 Stereo로 통일
            )
        
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        
        # 2. 씬 연결 (XFade 루프)
        v_stream, a_stream, current_total_duration = self._stitch_video_streams(v_streams, a_streams, scenes)

        # 3. 배속(Playback Speed) 적용
        # 영상과 나레이션(Voice)에만 배속을 적용하고, BGM은 원본 속도를 유지하기 위해 순서를 앞당김
        final_audio = a_stream 

        if abs(playback_speed - 1.0) > 0.01: # 1.0이 아닐 때만 적용
            if playback_speed < 0.5 or playback_speed > 4.0:
                self.logger.warning(f"⚠️ [Composer] 극단적 배속 ({playback_speed:.2f}x) 감지: 음질 저하나 처리 시간이 증가할 수 있습니다.")
            else:
                self.logger.info(f"⏩ [Speed] 배속 적용됨: x{playback_speed:.2f}")
            
            # Video Speed: setpts = PTS / SPEED, 그리고 FPS 30 강제 고정 (인코더 폭주 방지)
            v_stream = v_stream.filter('setpts', f"PTS/{playback_speed}").filter('fps', fps=30, round='up')
            
            # Audio Speed: atempo (0.5 ~ 2.0 지원, 그 외에는 체이닝 필요)
            # 예: 4배속 -> atempo=2.0, atempo=2.0
            speed_temp = playback_speed
            while speed_temp > 2.0:
                final_audio = final_audio.filter('atempo', 2.0)
                speed_temp /= 2.0
            
            if speed_temp < 0.5: # 0.5배속 미만 (Slow Motion)
                while speed_temp < 0.5:
                    final_audio = final_audio.filter('atempo', 0.5)
                    speed_temp *= 2.0
            
            # 남은 배수 적용 (0.5 <= speed <= 2.0)
            if abs(speed_temp - 1.0) > 0.01:
                final_audio = final_audio.filter('atempo', speed_temp)

        # 6. 워터마크 적용 (가장 마지막 단계에서 최상단 오버레이)
        v_stream = self._apply_watermark(v_stream)

        # 4. 오디오 사이드체인 (Ducking) 로직
        # 배속 처리된 오디오(나레이션)에 BGM을 믹싱 (BGM은 정속 유지됨)
        final_audio = self._apply_audio_ducking(final_audio, bgm_path, bgm_volume)

        # [Mastering] 오디오 음량 평준화 (Loudness Normalization)
        # [Removed] t3.small 메모리 부족 이슈로 비활성화 (dynaudnorm은 lookahead 버퍼 많이 씀)
        # final_audio = final_audio.filter('dynaudnorm', f=50, g=31)

        # 5. 최종 인코딩 (환경 변수에 따른 CPU/GPU 스위칭)
        use_gpu = os.getenv('USE_GPU_ACCELERATION', 'false').lower() == 'true'
        
        if use_gpu:
            self.logger.info(f"🚀 [Composer] 최종 인코딩 시작 (GPU Mode: h264_nvenc, Speed: {playback_speed}x)")
            # GPU 옵션: h264_nvenc, p5, CQ mode (VideoEngine과 동일 품질)
            output_args = {
                'vcodec': 'hevc_nvenc',
                'acodec': 'aac',
                'audio_bitrate': '128k',
                'ar': '44100',
                'pix_fmt': 'yuv420p',
                
                # [NVENC Optimized Setting]
                'preset': 'p4',           # Balanced Performance
                'cq': 25,                 # Constant Quality
                'qmin': 21, 'qmax': 29,   # Quality Range
                'b:v': '0',               # Disable CBR for CQ
                'maxrate:v': '12M',       # Peak Cap
                'bufsize:v': '24M',       # Buffer
                'profile:v': 'main',
                'level:v': '5.1',
                'rc-lookahead': 16,
                'spatial-aq': 1,
                'temporal-aq': 1,
                'bf': 3,
                
                # Stability
                'max_muxing_queue_size': '1024',
                'tag:v': 'hvc1'
            }
        else:
            self.logger.info(f"🚀 [Composer] 최종 인코딩 시작 (CPU Mode: libx264, Speed: {playback_speed}x)")
            # CPU 옵션: libx264, superfast
            output_args = {
                'vcodec': 'libx264',
                'acodec': 'aac',
                'audio_bitrate': '128k',
                'ar': '44100',
                'pix_fmt': 'yuv420p',
                'preset': 'superfast',
                'crf': 23,
                'threads': 1,
                'max_muxing_queue_size': 512
            }

        # [Debug] 입력 파일 상태 확인
        for i, clip_path in enumerate(clip_paths):
            if os.path.exists(clip_path):
                size_mb = os.path.getsize(clip_path) / (1024 * 1024)
                self.logger.debug(f"   📄 클립 {i}: {os.path.basename(clip_path)} ({size_mb:.2f} MB)")
            else:
                self.logger.error(f"   ❌ 클립 {i} 누락됨: {clip_path}")

        try:
            stream = ffmpeg.output(v_stream, final_audio, output_path, **output_args)
            
            # [Debug] 실행될 FFmpeg 명령어 로깅
            cmd_args = ffmpeg.compile(stream, overwrite_output=True)
            # cmd_args는 리스트이므로 문자열로 변환하여 출력
            self.logger.info(f"🛠️ [FFmpeg Command Info]:")
            self.logger.info(f"   {' '.join(cmd_args)}")

            ffmpeg.run(stream, capture_stdout=False, capture_stderr=True, overwrite_output=True)
            return output_path
        except ffmpeg.Error as e:
            err_log = e.stderr.decode('utf-8') if e.stderr else str(e)
            self.logger.error(f"❌ [Composer] 최종 합성 실패. 상세내역:\n{err_log}")
            # 장애 대응: 운영자가 즉시 알 수 있도록 예외 재발생
            raise CompositionError(
                "FFmpeg 최종 영상 합성 프로세스가 실패했습니다.", 
                details={"stderr": err_log},
                original_exception=e
            )


    def _stitch_video_streams(self, v_streams, a_streams, scenes) -> tuple:
        """씬과 씬 사이를 트랜지션으로 연결합니다."""
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        total_duration = scenes[0].duration

        for i in range(1, len(v_streams)):
            next_v, next_a, curr_scene = v_streams[i], a_streams[i], scenes[i]
            trans_obj = getattr(curr_scene, 'transition', None)
            trans_dur = getattr(trans_obj, 'duration', 0.5) if trans_obj and trans_obj.type != 'none' else 0.0
            
            if trans_dur > 0:
                # [SafeGuard] 트랜지션 길이가 앞 영상이나 뒷 영상보다 길면 오류 발생 (음수 오프셋 등)
                # 앞 영상 합산 길이(total_duration)와 현재 씬 길이(curr_scene.duration) 중 작은 값보다 작아야 함
                # 안전 마진 0.1초 확보
                max_allowed = min(total_duration, curr_scene.duration) - 0.1
                if max_allowed < 0: max_allowed = 0
                
                if trans_dur > max_allowed:
                    self.logger.warning(f"⚠️ [Composer] 트랜지션 길이 자동 조정: {trans_dur:.2f}s -> {max_allowed:.2f}s (영상 길이 초과 방지)")
                    trans_dur = max_allowed
                
                # 조정 후에도 너무 짧으면 트랜지션 취소 (최소 0.1초)
                if trans_dur < 0.1:
                    offset = total_duration # 단순 연결
                    trans_dur = 0
                else:
                    offset = total_duration - trans_dur
                
                if trans_dur > 0:
                    trans_name = self._get_ffmpeg_transition(trans_obj.type, trans_obj.direction)
                    
                    v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', transition=trans_name, duration=trans_dur, offset=offset)
                    a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', d=trans_dur, c1='tri', c2='tri')
                    total_duration = offset + curr_scene.duration
                else:
                     # Fallback to simple concat
                    joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                    v_stream, a_stream = joined[0], joined[1]
                    total_duration += curr_scene.duration
            else:
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream, a_stream = joined[0], joined[1]
                total_duration += curr_scene.duration
        
        return v_stream, a_stream, total_duration

    def _apply_audio_ducking(self, main_audio, bgm_path: str, bgm_volume: float = 0.3):
        """BGM이 있을 경우 사이드체인(Ducking) 효과를 적용합니다."""
        if not (bgm_path and os.path.exists(bgm_path)):
            self.logger.info("🔇 [Audio-Mix] BGM 없음. 원본 오디오(나레이션)만 사용합니다.")
            return main_audio

        self.logger.info(f"🎵 [Audio-Mix] BGM 파일 감지됨: {os.path.basename(bgm_path)} (Volume: {bgm_volume})")
        self.logger.debug("   🎚️ Sidechain Compression 활성화 (Ratio=12, Threshold=0.1)")
        
        # asplit 노드를 변수에 담고 인덱스로 접근하여 ValueError 해결
        # main_audio(나레이션)를 두 갈래로 복사: 하나는 트리거용, 하나는 믹싱용
        a_split_node = main_audio.filter_multi_output('asplit')
        voice_trigger = a_split_node[0]  # 사이드체인 압축 트리거용
        voice_main = a_split_node[1]     # 최종 합성용 배경 목소리
        
        # 1. BGM 전처리: 44.1kHz 모노로 변환 및 사용자 설정 볼륨 적용 (배경음 역할)
        bgm_node = (
            ffmpeg.input(bgm_path, stream_loop=-1)
            .audio.filter('aresample', 44100)
            .filter('aformat', channel_layouts='stereo') # [Fix] BGM도 Stereo로 통일
            .filter('volume', bgm_volume)
        )
        
        # 2. Sidechain Compress: 목소리 신호(voice_trigger)가 감지되면 BGM(bgm_node)을 압축
        # - threshold=0.1: 목소리가 이 레벨을 넘으면 압축 시작
        # - ratio=12: 압축 비율 (강하게 누름)
        ducked_bgm = ffmpeg.filter([bgm_node, voice_trigger], 'sidechaincompress', threshold=0.1, ratio=12)
        
        # 3. Final Mix: 원본 목소리와 압축된 BGM을 믹싱
        # - duration='first': 영상 길이에 맞춰 오디오 자름
        # - weights='1 1': 두 오디오의 볼륨을 줄이지 않고 그대로 합침 (소리 작아짐 방지)
        return ffmpeg.filter([voice_main, ducked_bgm], 'amix', inputs=2, duration='first', weights='1 1')

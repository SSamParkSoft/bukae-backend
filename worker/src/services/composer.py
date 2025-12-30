import ffmpeg
import os
import logging
from typing import List
from src.dtos import Scene

logger = logging.getLogger(__name__)

class Composer:
    def __init__(self, work_dir: str):
        self.work_dir = work_dir

    def _get_ffmpeg_transition(self, type_name: str, direction: str = None) -> str:
        # 기존 로직 유지
        type_name = (type_name or 'fade').lower()
        direction = (direction or 'left').lower()
        transitions = {
            'fade': 'fade',
            'slide': f'slide{direction}',
            'wipe': f'wipe{direction}',
            'zoom': 'circleopen',
            'pixelize': 'pixelize'
        }
        return transitions.get(type_name, 'fade')

    def concat_with_transitions(self, clip_paths: List[str], scenes: List[Scene], bgm_path: str = None) -> str:
        """
        [고도화 리팩토링]
        1. 오디오 사이드체인(Ducking): 목소리가 나올 때 BGM 볼륨 자동 조절
        2. 리소스 최적화: t3.small 환경을 위한 스레드 및 프리셋 조정
        3. 필터 정규화: 모든 클립의 오디오 샘플링 레이트 강제 통일
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        v_streams = []
        a_streams = []
        
        # 1. 입력 스트림 규격 정규화 (전처리)
        for p in clip_paths:
            inp = ffmpeg.input(p)
            # 비디오 TB/SAR 정규화
            v_streams.append(
                inp.video
                .filter('setpts', 'PTS-STARTPTS')
                .filter('settb', 'AVTB')
                .filter('setsar', 1)
            )
            # 오디오 샘플링 레이트(44100Hz) 및 포맷 정규화 (합성 오류 방지)
            a_streams.append(
                inp.audio
                .filter('asetpts', 'PTS-STARTPTS')
                .filter('aresample', 44100)
            )
        
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        current_total_duration = scenes[0].duration

        # 2. 클립 연결 (XFade 루프)
        for i in range(1, len(v_streams)):
            next_v = v_streams[i]
            next_a = a_streams[i]
            curr_scene = scenes[i]
            
            trans_obj = getattr(curr_scene, 'transition', None)
            trans_dur = getattr(trans_obj, 'duration', 0.5) if trans_obj and trans_obj.type != 'none' else 0.0
            
            if trans_dur > 0:
                xfade_offset = current_total_duration - trans_dur
                trans_name = self._get_ffmpeg_transition(trans_obj.type, trans_obj.direction)
                
                v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', 
                                       transition=trans_name, duration=trans_dur, offset=xfade_offset)
                a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', 
                                       d=trans_dur, c1='tri', c2='tri')
                
                current_total_duration = xfade_offset + curr_scene.duration
            else:
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream = joined[0]
                a_stream = joined[1]
                current_total_duration += curr_scene.duration

        # 3. [고도화] 오디오 사이드체인 게이트 (Ducking)
        # 목소리(a_stream)가 나올 때 BGM 볼륨을 -15dB 줄여 가독성 확보
        final_audio = a_stream
        if bgm_path and os.path.exists(bgm_path):
            bgm_input = ffmpeg.input(bgm_path, stream_loop=-1)
            
            # BGM 전처리: 볼륨 조정 및 페이드 아웃
            bgm_processed = (
                bgm_input.audio
                .filter('volume', 0.2)
                .filter('afade', t='out', st=max(0, current_total_duration - 2), d=2)
            )
            
            # sidechain 필터 적용: a_stream(목소리)의 레벨에 따라 bgm 볼륨 동적 조절
            # 목소리가 있으면 BGM이 줄어들고, 없으면 다시 커짐
            final_audio = ffmpeg.filter([bgm_processed, a_stream], 'sidechaincompress', 
                                      threshold=0.1, ratio=20, attack=20, release=200).filter('amix', inputs=2, duration='first')

        # 4. 최종 인코딩 최적화 (t3.small 맞춤형)
        logger.info(f"🚀 [Composer] 최종 합성 시작 (Duration: {current_total_duration:.2f}s)")
        
        output_params = {
            'vcodec': 'libx264',
            'crf': 22,               # 품질과 용량의 균형
            'preset': 'superfast',    # t3.small의 CPU 및 메모리 보호를 위해 필수
            'movflags': 'faststart',
            'pix_fmt': 'yuv420p',
            'r': 30,
            'acodec': 'aac',
            'ar': '44100',
            'audio_bitrate': '192k',
            'threads': 1,            # t3.small의 2 vCPU 환경에서 컨텍스트 스위칭 최소화
            'metadata': f'title=Bukae_{scenes[0].sceneId}'
        }

        try:
            (
                ffmpeg
                .output(v_stream, final_audio, output_path, **output_params)
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            return output_path
        except ffmpeg.Error as e:
            err_msg = e.stderr.decode('utf8') if e.stderr else "FFmpeg 에러 로그 없음"
            logger.error(f"❌ [Composer] 합병 실패:\n{err_msg}")
            raise RuntimeError(f"최종 합성 실패")
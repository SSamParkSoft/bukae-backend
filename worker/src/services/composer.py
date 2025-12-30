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
        type_name = (type_name or 'fade').lower()
        direction = (direction or 'left').lower()
        transitions = {
            'fade': 'fade', 'slide': f'slide{direction}',
            'wipe': f'wipe{direction}', 'zoom': 'circleopen', 'pixelize': 'pixelize'
        }
        return transitions.get(type_name, 'fade')

    def concat_with_transitions(self, clip_paths: List[str], scenes: List[Scene], bgm_path: str = None) -> str:
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        # 1. 입력 스트림 전처리 (모노 규격화로 amix 안정성 확보)
        v_streams = []
        a_streams = []
        for p in clip_paths:
            inp = ffmpeg.input(p)
            v_streams.append(inp.video.filter('setsar', 1))
            a_streams.append(inp.audio.filter('aresample', 44100).filter('pan', 'mono|c0=c0'))
        
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        current_total_duration = scenes[0].duration

        # 2. 씬 연결 로직 (기존 유지)
        for i in range(1, len(v_streams)):
            next_v, next_a, curr_scene = v_streams[i], a_streams[i], scenes[i]
            trans_obj = getattr(curr_scene, 'transition', None)
            trans_dur = getattr(trans_obj, 'duration', 0.5) if trans_obj and trans_obj.type != 'none' else 0.0
            
            if trans_dur > 0:
                offset = current_total_duration - trans_dur
                trans_name = self._get_ffmpeg_transition(trans_obj.type, trans_obj.direction)
                v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', transition=trans_name, duration=trans_dur, offset=offset)
                a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', d=trans_dur, c1='tri', c2='tri')
                current_total_duration = offset + curr_scene.duration
            else:
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream, a_stream = joined[0], joined[1]
                current_total_duration += curr_scene.duration

        # 3. [핵심 리팩토링] 오디오 복제 및 사이드체인 합성 ✨
        if bgm_path and os.path.exists(bgm_path):
            # 목소리 스트림을 2개로 복제 (asplit)
            # a_split[0]은 사이드체인 트리거용, a_split[1]은 최종 믹싱용
            a_split = a_stream.filter_multi_output('asplit')
            
            bgm_node = (
                ffmpeg.input(bgm_path, stream_loop=-1)
                .audio.filter('aresample', 44100).filter('pan', 'mono|c0=c0').filter('volume', 0.15)
            )
            
            # [수정] 첫 번째 복제본(a_split[0])으로 BGM을 누름 (Ducking)
            ducked_bgm = ffmpeg.filter([bgm_node, a_split[0]], 'sidechaincompress', threshold=0.1, ratio=12)
            
            # [수정] 두 번째 복제본(a_split[1])과 눌린 BGM을 최종 병합
            final_audio = ffmpeg.filter([a_split[1], ducked_bgm], 'amix', inputs=2, duration='first')
        else:
            final_audio = a_stream

        # 4. 최종 인코딩 최적화
        logger.info(f"🚀 [Composer] 최종 인코딩 시작 (Duration: {current_total_duration:.2f}s)")
        try:
            (
                ffmpeg.output(v_stream, final_audio, output_path,
                             vcodec='libx264', acodec='aac', preset='veryfast',
                             crf=23, threads=1, audio_bitrate='128k', ar='44100')
                .overwrite_output()
                .run(capture_stdout=True, capture_stderr=True)
            )
            return output_path
        except ffmpeg.Error as e:
            logger.error(f"❌ [Composer] 최종 합성 실패:\n{e.stderr.decode('utf-8')}")
            raise RuntimeError("FFmpeg 필터 그래프 구성 오류")
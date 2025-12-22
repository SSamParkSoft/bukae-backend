import ffmpeg
import os
import logging
from typing import List
from src.dtos import Scene

logger = logging.getLogger(__name__)

class Composer:
    def __init__(self, work_dir: str):
        self.work_dir = work_dir

    def concat_with_transitions(self, clip_paths: List[str], scenes: List[Scene], bgm_path: str = None) -> str:
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        # 1. 모든 클립을 입력 스트림으로 로드
        input_streams = [ffmpeg.input(p) for p in clip_paths]
        
        v_stream = input_streams[0].video
        a_stream = input_streams[0].audio
        
        # 현재까지 물리적으로 이어진 영상의 끝점 (트랜지션 제외 순수 길이)
        current_total_duration = scenes[0].duration

        for i in range(1, len(input_streams)):
            next_v = input_streams[i].video
            next_a = input_streams[i].audio
            curr_scene = scenes[i]
            
            trans_dur = curr_scene.transition.duration if curr_scene.transition.type != 'none' else 0.0
            
            if trans_dur > 0:
                # [Case A] 트랜지션이 있는 경우: xfade / acrossfade 사용
                xfade_offset = current_total_duration - trans_dur
                ffmpeg_trans_name = self._get_ffmpeg_transition(curr_scene.transition.type, curr_scene.transition.direction)
                
                logger.info(f"🎞️ [Composer] Clip {i} 연결 (XFade): Offset {xfade_offset}s | Trans {trans_dur}s")
                
                v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', 
                                       transition=ffmpeg_trans_name, 
                                       duration=trans_dur, offset=xfade_offset)
                a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', 
                                       d=trans_dur, c1='tri', c2='tri')
                
                # 트랜지션만큼 길이가 줄어듦
                current_total_duration = xfade_offset + curr_scene.duration
            else:
                # [Case B] 트랜지션이 없는 경우: 안정적인 concat 사용
                logger.info(f"🎞️ [Composer] Clip {i} 연결 (Direct): Offset {current_total_duration}s")
                
                # 영상과 오디오를 단순 연결
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream = joined[0]
                a_stream = joined[1]
                
                current_total_duration += curr_scene.duration

        # 2. BGM 믹싱
        if bgm_path and os.path.exists(bgm_path):
            bgm_inp = ffmpeg.input(bgm_path, stream_loop=-1).filter('volume', 0.15)
            a_stream = ffmpeg.filter([a_stream, bgm_inp], 'amix', inputs=2, duration='first')

        # 3. 최종 출력 (FPS 및 포맷 강제 지정으로 싱크 보정)
        try:
            logger.info(f"🚀 [Composer] 최종 렌더링 시작... 목표 길이: {current_total_duration}s")
            (
                ffmpeg
                .output(v_stream, a_stream, output_path,
                        vcodec='libx264', acodec='aac', 
                        r=30, pix_fmt='yuv420p', # FPS와 픽셀포맷 고정
                        preset='medium', # 품질을 위해 medium 권장
                        shortest=None) # amix의 duration=first와 충돌 방지
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            return output_path
        except ffmpeg.Error as e:
            logger.error(f"❌ [Composer] 에러: {e.stderr.decode('utf8')}")
            raise e
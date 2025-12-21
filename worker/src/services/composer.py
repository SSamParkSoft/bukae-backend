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
        if not type_name or type_name == 'none': return 'fade'
        type_name = type_name.lower()
        direction = direction.lower() if direction else 'left'
        if type_name == 'slide': return f"slide{direction}"
        if type_name == 'wipe': return f"wipe{direction}"
        if type_name == 'zoom': return 'circleopen'
        return 'fade'

    def concat_with_transitions(self, clip_paths: List[str], scenes: List[Scene], bgm_path: str = None) -> str:
        """
        [최종 수정] 누적 오프셋을 정확히 계산하여 전체 영상 길이를 보장합니다.
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        input_streams = [ffmpeg.input(p) for p in clip_paths]

        # 1. 초기 스트림 (첫 번째 클립)
        joined_video = input_streams[0].video
        joined_audio = input_streams[0].audio
        
        # [핵심] current_offset은 현재까지 '물리적으로 이어진 영상의 총 길이'입니다.
        current_offset = scenes[0].duration

        # 2. 트랜지션 루프
        for i in range(1, len(input_streams)):
            next_video = input_streams[i].video
            next_audio = input_streams[i].audio
            curr_scene = scenes[i]
            
            # 트랜지션 설정
            is_none = curr_scene.transition.type == 'none'
            trans_dur = 0.0 if is_none else curr_scene.transition.duration
            ffmpeg_trans_name = self._get_ffmpeg_transition(curr_scene.transition.type, curr_scene.transition.direction)
            
            # [핵심 계산] xfade_offset = (현재까지의 총 길이) - (겹칠 시간)
            xfade_offset = current_offset - trans_dur
            if xfade_offset < 0: xfade_offset = 0

            logger.info(f"🎞️ [Composer] Clip {i} 연결: Offset {xfade_offset}s | Trans {trans_dur}s")

            # 영상 필터 (xfade)
            joined_video = ffmpeg.filter(
                [joined_video, next_video],
                'xfade',
                transition=ffmpeg_trans_name,
                duration=trans_dur,
                offset=xfade_offset
            )
            
            # 오디오 필터 (acrossfade)
            joined_audio = ffmpeg.filter(
                [joined_audio, next_audio],
                'acrossfade',
                d=trans_dur,
                c1='tri', c2='tri'
            )
            
            # [핵심] 다음 오프셋 업데이트: (현재 시작점) + (새 클립 길이)
            current_offset = xfade_offset + curr_scene.duration

        # 3. BGM 믹싱
        final_audio = joined_audio
        if bgm_path and os.path.exists(bgm_path):
            bgm_inp = ffmpeg.input(bgm_path, stream_loop=-1).filter('volume', 0.2)
            final_audio = ffmpeg.filter([joined_audio, bgm_inp], 'amix', inputs=2, duration='first')

        # 4. 최종 출력
        try:
            logger.info(f"🚀 [Composer] 최종 렌더링... 예상 길이: {current_offset}s")
            (
                ffmpeg
                .output(joined_video, final_audio, output_path,
                        vcodec='libx264', acodec='aac', r=30, preset='ultrafast')
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            return output_path
        except ffmpeg.Error as e:
            logger.error(f"❌ [Composer] 에러: {e.stderr.decode('utf8')}")
            raise e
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
        """
        [헬퍼 메서드] 
        - 트랜지션 타입을 FFmpeg xfade 필터 전용 이름으로 변환합니다.
        - 클래스 내부에 정의되어 있어야 self._get_ffmpeg_transition으로 호출 가능합니다.
        """
        if not type_name:
            return 'fade'
            
        type_name = type_name.lower()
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
        [메인 메서드]
        - 트랜지션 유무를 판단하여 xfade 또는 direct concat으로 영상을 결합합니다.
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        # 1. 모든 클립 로드 및 타임라인 초기화 (PTS 리셋)
        input_streams = [
            ffmpeg.input(p).filter('setpts', 'PTS-STARTPTS') 
            for p in clip_paths
        ]
        
        v_stream = input_streams[0].video
        a_stream = input_streams[0].audio
        
        # 첫 번째 씬의 실제 렌더링 길이
        current_total_duration = scenes[0].duration

        # 2. 클립 연결 루프 (두 번째 클립부터 시작)
        for i in range(1, len(input_streams)):
            next_v = input_streams[i].video
            next_a = input_streams[i].audio
            curr_scene = scenes[i]
            
            # [안전장치] transition 객체가 아예 없을 경우 대비
            trans_obj = getattr(curr_scene, 'transition', None)
            trans_type = getattr(trans_obj, 'type', 'none') if trans_obj else 'none'
            trans_dur = getattr(trans_obj, 'duration', 0.0) if trans_obj and trans_type != 'none' else 0.0
            
            if trans_dur > 0:
                # [Case A] xfade 기반 연결
                xfade_offset = current_total_duration - trans_dur
                trans_dir = getattr(trans_obj, 'direction', 'left')
                
                # 내부 헬퍼 메서드 호출 (self 필수)
                trans_name = self._get_ffmpeg_transition(trans_type, trans_dir)
                
                logger.info(f"🎞️ [Composer] Clip {i} 연결 (XFade): {trans_name} | Offset: {xfade_offset:.2f}s")
                
                v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', 
                                       transition=trans_name, 
                                       duration=trans_dur, offset=xfade_offset)
                a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', 
                                       d=trans_dur, c1='tri', c2='tri')
                
                current_total_duration = xfade_offset + curr_scene.duration
            else:
                # [Case B] 트랜지션 없음 (안정적인 Direct Concat)
                logger.info(f"🎞️ [Composer] Clip {i} 연결 (Direct): {current_total_duration:.2f}s")
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream = joined[0]
                a_stream = joined[1]
                
                current_total_duration += curr_scene.duration

        # 3. BGM 믹싱 및 엔딩 페이드아웃
        final_audio = a_stream
        if bgm_path and os.path.exists(bgm_path):
            bgm_stream = (
                ffmpeg.input(bgm_path, stream_loop=-1)
                .filter('volume', 0.15)
                .filter('afade', t='out', st=max(0, current_total_duration - 2), d=2)
            )
            final_audio = ffmpeg.filter([a_stream, bgm_stream], 'amix', inputs=2, duration='first')

        # 4. 최종 인코딩 최적화 출력
        logger.info(f"🚀 [Composer] 최종 렌더링 개시 (예상 길이: {current_total_duration:.2f}s)")
        
        output_params = {
            'vcodec': 'libx264',
            'crf': 21,
            'preset': 'medium',
            'movflags': 'faststart',
            'pix_fmt': 'yuv420p',
            'r': 30,
            'acodec': 'aac',
            'audio_bitrate': '192k',
            'metadata': 'title=Studio Bukae Video'
        }

        try:
            (
                ffmpeg
                .output(v_stream, final_audio, output_path, **output_params)
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            return output_path
        except ffmpeg.Error as e:
            err_msg = e.stderr.decode('utf8') if e.stderr else "FFmpeg 렌더링 에러"
            logger.error(f"❌ [Composer] 최종 렌더링 실패:\n{err_msg}")
            raise RuntimeError(f"최종 영상 합성 중 오류가 발생했습니다.")
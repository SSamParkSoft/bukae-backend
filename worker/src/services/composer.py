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
        [헬퍼] 트랜지션 타입을 FFmpeg xfade 필터 전용 이름으로 변환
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
        [고도화] 여러 씬 클립을 트랜지션 효과와 함께 하나의 영상으로 합성
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        # 1. 입력 스트림 분리 처리 (ValueError: split filter 에러 원천 차단)
        # 비디오와 오디오를 별도 리스트로 관리하여 필터 그래프 꼬임을 방지합니다.
        v_streams = []
        a_streams = []
        
        for p in clip_paths:
            inp = ffmpeg.input(p)
            # 비디오/오디오 각각에 대해 PTS 리셋 필터를 개별 적용 (가장 안전한 방식)
            v_streams.append(inp.video.filter('setpts', 'PTS-STARTPTS'))
            a_streams.append(inp.audio.filter('asetpts', 'PTS-STARTPTS'))
        
        # 첫 번째 스트림으로 초기화
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        current_total_duration = scenes[0].duration

        # 2. 클립 연결 루프
        for i in range(1, len(v_streams)):
            next_v = v_streams[i]
            next_a = a_streams[i]
            curr_scene = scenes[i]
            
            # transition 객체 안전하게 획득
            trans_obj = getattr(curr_scene, 'transition', None)
            trans_type = getattr(trans_obj, 'type', 'none') if trans_obj else 'none'
            trans_dur = getattr(trans_obj, 'duration', 0.0) if trans_obj and trans_type != 'none' else 0.0
            
            if trans_dur > 0:
                # [Case A] 트랜지션 적용 (xfade / acrossfade)
                xfade_offset = current_total_duration - trans_dur
                trans_dir = getattr(trans_obj, 'direction', 'left')
                trans_name = self._get_ffmpeg_transition(trans_type, trans_dir)
                
                logger.info(f"🎞️ [Composer] Clip {i} 연결 (XFade): {trans_name} | Offset: {xfade_offset:.2f}s")
                
                v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', 
                                       transition=trans_name, 
                                       duration=trans_dur, offset=xfade_offset)
                a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', 
                                       d=trans_dur, c1='tri', c2='tri')
                
                # 트랜지션 겹침 구간만큼 전체 길이를 조정
                current_total_duration = xfade_offset + curr_scene.duration
            else:
                # [Case B] 트랜지션 없음 (Direct Concat)
                logger.info(f"🎞️ [Composer] Clip {i} 연결 (Direct): {current_total_duration:.2f}s")
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream = joined[0]
                a_stream = joined[1]
                current_total_duration += curr_scene.duration

        # 3. BGM 믹싱 (BGM이 있을 경우에만 처리)
        final_audio = a_stream
        if bgm_path and os.path.exists(bgm_path):
            bgm_stream = (
                ffmpeg.input(bgm_path, stream_loop=-1)
                .filter('volume', 0.15)
                # 영상 종료 2초 전부터 페이드 아웃 시작
                .filter('afade', t='out', st=max(0, current_total_duration - 2), d=2)
            )
            final_audio = ffmpeg.filter([a_stream, bgm_stream], 'amix', inputs=2, duration='first')

        # 4. 최종 인코딩 파라미터 최적화
        logger.info(f"🚀 [Composer] 최종 렌더링 시작 (목표 길이: {current_total_duration:.2f}s)")
        
        output_params = {
            'vcodec': 'libx264',
            'crf': 21,
            'preset': 'medium',
            'movflags': 'faststart',  # 웹 재생 최적화 (MOOV atom 이동)
            'pix_fmt': 'yuv420p',
            'r': 30,
            'acodec': 'aac',
            'audio_bitrate': '192k',
            'metadata': 'title=Studio Bukae Generated Video'
        }

        try:
            (
                ffmpeg
                .output(v_stream, final_audio, output_path, **output_params)
                .run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            )
            return output_path
        except ffmpeg.Error as e:
            err_msg = e.stderr.decode('utf8') if e.stderr else "상세 로그 없음"
            logger.error(f"❌ [Composer] FFmpeg 렌더링 실패:\n{err_msg}")
            raise RuntimeError(f"최종 합성 실패: {err_msg}")
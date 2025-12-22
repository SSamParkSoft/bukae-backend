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
        수정 사항: Timebase 및 SAR 정규화 필터 추가
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        v_streams = []
        a_streams = []
        
        # ---------------------------------------------------------
        # [핵심 수정] 모든 입력 스트림의 규격(Timebase, SAR)을 강제 통일
        # ---------------------------------------------------------
        for p in clip_paths:
            inp = ffmpeg.input(p)
            # settb=AVTB: FFmpeg 기본 시간 단위로 통일 (Timebase Mismatch 해결)
            # setsar=1: 픽셀 종횡비를 1:1로 고정 (합성 시 화면 깨짐 방지)
            v_streams.append(
                inp.video
                .filter('setpts', 'PTS-STARTPTS')
                .filter('settb', 'AVTB')
                .filter('setsar', 1)
            )
            a_streams.append(
                inp.audio
                .filter('asetpts', 'PTS-STARTPTS')
            )
        
        # 첫 번째 스트림 초기화
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        current_total_duration = scenes[0].duration

        # 2. 클립 연결 루프
        for i in range(1, len(v_streams)):
            next_v = v_streams[i]
            next_a = a_streams[i]
            curr_scene = scenes[i]
            
            trans_obj = getattr(curr_scene, 'transition', None)
            trans_type = getattr(trans_obj, 'type', 'none') if trans_obj else 'none'
            trans_dur = getattr(trans_obj, 'duration', 0.0) if trans_obj and trans_type != 'none' else 0.0
            
            if trans_dur > 0:
                # [Case A] 트랜지션 적용 (xfade / acrossfade)
                xfade_offset = current_total_duration - trans_dur
                trans_dir = getattr(trans_obj, 'direction', 'left')
                trans_name = self._get_ffmpeg_transition(trans_type, trans_dir)
                
                logger.info(f"🎞️ [Composer] Clip {i} 연결 (XFade): {trans_name} | Offset: {xfade_offset:.2f}s")
                
                # 정규화된 스트림을 사용하여 xfade 적용
                v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', 
                                       transition=trans_name, 
                                       duration=trans_dur, offset=xfade_offset)
                a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', 
                                       d=trans_dur, c1='tri', c2='tri')
                
                current_total_duration = xfade_offset + curr_scene.duration
            else:
                # [Case B] 트랜지션 없음 (Direct Concat)
                logger.info(f"🎞️ [Composer] Clip {i} 연결 (Direct): {current_total_duration:.2f}s")
                # concat 시에도 규격이 맞아야 함
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream = joined[0]
                a_stream = joined[1]
                current_total_duration += curr_scene.duration

        # 3. BGM 믹싱
        final_audio = a_stream
        if bgm_path and os.path.exists(bgm_path):
            bgm_stream = (
                ffmpeg.input(bgm_path, stream_loop=-1)
                .filter('volume', 0.15)
                .filter('afade', t='out', st=max(0, current_total_duration - 2), d=2)
            )
            # amix 적용 시 오디오 샘플링 레이트 차이 방지를 위해 내부적으로 처리됨
            final_audio = ffmpeg.filter([a_stream, bgm_stream], 'amix', inputs=2, duration='first')

        # 4. 최종 인코딩 (속도보다 안정성을 위해 필수 옵션 지정)
        logger.info(f"🚀 [Composer] 최종 렌더링 시작 (목표 길이: {current_total_duration:.2f}s)")
        
        output_params = {
            'vcodec': 'libx264',
            'crf': 21,
            'preset': 'medium',
            'movflags': 'faststart',
            'pix_fmt': 'yuv420p', # 호환성 보장
            'r': 30,
            'acodec': 'aac',
            'ar': '44100',      # 오디오 샘플링 레이트 강제 통일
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
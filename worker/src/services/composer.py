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

    def _get_ffmpeg_transition(self, type_name: str, direction: str = None) -> str:
        """씬 전환 효과 매핑"""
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
        [최종 병기: 오디오 사이드체인 및 안정적 합성]
        1. 이스케이프 해결: pan 대신 aformat을 사용하여 필터 구문 오류 방지.
        2. 스트림 복제: asplit 노드를 인덱싱([0], [1])으로 접근하여 Unpack 에러 해결.
        3. 운영 안정성: t3.small 리소스 보호를 위해 싱글 스레드 인코딩 강제.
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        v_streams = []
        a_streams = []
        
        # 1. 입력 스트림 전처리 및 규격 정규화 (모노 44.1k 통일)
        for p in clip_paths:
            inp = ffmpeg.input(p)
            v_streams.append(inp.video.filter('setsar', 1))
            a_streams.append(
                inp.audio
                .filter('aresample', 44100)
                .filter('aformat', channel_layouts='mono')
            )
        
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        current_total_duration = scenes[0].duration

        # 2. 씬 연결 (XFade 루프)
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

        # 3. [핵심 수정] 오디오 사이드체인 (Ducking) 로직 ✨
        if bgm_path and os.path.exists(bgm_path):
            # [수정 지점] asplit 노드를 변수에 담고 인덱스로 접근하여 ValueError 해결
            a_split_node = a_stream.filter_multi_output('asplit')
            voice_trigger = a_split_node[0]  # 사이드체인 압축 트리거용
            voice_main = a_split_node[1]     # 최종 합성용 배경 목소리
            
            bgm_node = (
                ffmpeg.input(bgm_path, stream_loop=-1)
                .audio.filter('aresample', 44100)
                .filter('aformat', channel_layouts='mono')
                .filter('volume', 0.15)
            )
            
            # 목소리(voice_trigger)가 들릴 때 BGM(bgm_node)을 압축
            ducked_bgm = ffmpeg.filter([bgm_node, voice_trigger], 'sidechaincompress', threshold=0.1, ratio=12)
            
            # 압축된 BGM과 원본 목소리(voice_main) 병합
            final_audio = ffmpeg.filter([voice_main, ducked_bgm], 'amix', inputs=2, duration='first')
        else:
            final_audio = a_stream

        # [Mastering] 오디오 음량 평준화 (Loudness Normalization)
        # dynaudnorm: 싱글 패스 동적 정규화 필터 (CPU 부하 적음)
        # - f=50: 프레임 길이 (ms)
        # - g=31: 가우시안 필터 크기 (반응 속도 조절)
        final_audio = final_audio.filter('dynaudnorm', f=50, g=31)

        # 4. 최종 인코딩 (t3.small 최적화)
        self.logger.info(f"🚀 [Composer] 최종 인코딩 시작 (예상 길이: {current_total_duration:.2f}s)")
        
        try:
            (
                ffmpeg.output(v_stream, final_audio, output_path,
                             vcodec='libx264', acodec='aac', preset='superfast',
                             crf=23, threads=1, audio_bitrate='128k', ar='44100')
                .overwrite_output()
                .run(capture_stdout=True, capture_stderr=True)
            )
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
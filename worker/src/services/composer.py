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
            'fade': 'fade',
            'slide': f'slide{direction}',
            'wipe': f'wipe{direction}',
            'zoom': 'circleopen',
            'pixelize': 'pixelize'
        }
        return transitions.get(type_name, 'fade')

    def concat_with_transitions(self, clip_paths: List[str], scenes: List[Scene], bgm_path: str = None) -> str:
        """
        [운영 최적화 리팩토링]
        1. 명시적 스트림 인덱싱: amix 및 sidechain 필터의 레이블링 오류 원천 차단.
        2. 오디오 규격 강제 통일: 모든 오디오 스트림을 믹싱 전 44100Hz/Mono로 정규화.
        3. t3.small 안정성: 재귀적 필터 생성 대신 스트림 변수 명시적 관리.
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        # 1. 입력 스트림 전처리 (모든 클립의 규격을 미리 맞춤)
        v_streams = []
        a_streams = []
        for p in clip_paths:
            inp = ffmpeg.input(p)
            v_streams.append(inp.video.filter('setsar', 1))
            # 믹싱 안정성을 위해 모든 씬 오디오를 44.1k 모노로 통일
            a_streams.append(inp.audio.filter('aresample', 44100).filter('pan', 'mono|c0=c0'))
        
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        current_total_duration = scenes[0].duration

        # 2. XFade 루프 (비디오/오디오 전환 효과 적용)
        for i in range(1, len(v_streams)):
            next_v = v_streams[i]
            next_a = a_streams[i]
            curr_scene = scenes[i]
            
            trans_obj = getattr(curr_scene, 'transition', None)
            trans_dur = getattr(trans_obj, 'duration', 0.5) if trans_obj and trans_obj.type != 'none' else 0.0
            
            if trans_dur > 0:
                offset = current_total_duration - trans_dur
                trans_name = self._get_ffmpeg_transition(trans_obj.type, trans_obj.direction)
                
                v_stream = ffmpeg.filter([v_stream, next_v], 'xfade', transition=trans_name, duration=trans_dur, offset=offset)
                a_stream = ffmpeg.filter([a_stream, next_a], 'acrossfade', d=trans_dur, c1='tri', c2='tri')
                current_total_duration = offset + curr_scene.duration
            else:
                # 전환 효과 없을 시 단순 연결
                joined = ffmpeg.concat(v_stream, a_stream, next_v, next_a, v=1, a=1).node
                v_stream = joined[0]
                a_stream = joined[1]
                current_total_duration += curr_scene.duration

        # 3. [개선] 오디오 사이드체인 및 최종 믹싱
        if bgm_path and os.path.exists(bgm_path):
            # BGM 전처리: 씬 오디오와 동일한 44.1k 모노로 변환 (필수 ✨)
            bgm_node = (
                ffmpeg.input(bgm_path, stream_loop=-1)
                .audio
                .filter('aresample', 44100)
                .filter('pan', 'mono|c0=c0')
                .filter('volume', 0.15)
            )
            
            # [수정] sidechaincompress: bgm을 a_stream(목소리)에 맞춰 누름
            # 첫 번째 입력(bgm)이 변형 대상, 두 번째 입력(목소리)이 트리거
            ducked_bgm = ffmpeg.filter([bgm_node, a_stream], 'sidechaincompress', threshold=0.1, ratio=12)
            
            # [수정] amix: 눌린 BGM과 목소리를 최종 병합 (명시적 인덱싱 사용)
            # duration=first를 통해 영상 길이에 맞춤
            final_audio = ffmpeg.filter([a_stream, ducked_bgm], 'amix', inputs=2, duration='first')
        else:
            final_audio = a_stream

        # 4. 최종 인코딩 (t3.small 리소스 보존 설정)
        logger.info(f"🚀 [Composer] 최종 인코딩 시작 (Duration: {current_total_duration:.2f}s)")
        
        try:
            (
                ffmpeg
                .output(v_stream, final_audio, output_path,
                        vcodec='libx264', acodec='aac', 
                        preset='veryfast',  # superfast보다 안정적인 압축률
                        crf=23, threads=1,  # t3.small의 CPU 폭주 방지
                        audio_bitrate='128k', ar='44100')
                .overwrite_output()
                .run(capture_stdout=True, capture_stderr=True)
            )
            return output_path
        except ffmpeg.Error as e:
            # 운영자가 바로 원인을 알 수 있도록 한글 로그와 stderr 출력
            err_log = e.stderr.decode('utf-8') if e.stderr else str(e)
            logger.error(f"❌ [Composer] 최종 합성 실패. 상세내역:\n{err_log}")
            # 장애 발생 시 복구 의도를 담아 예외 재발생
            raise RuntimeError("FFmpeg 합성 프로세스 오류 발생")
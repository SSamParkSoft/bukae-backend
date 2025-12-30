import ffmpeg
import os
import logging
import subprocess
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
        """
        [세계 최강 개발자의 최종 병기]
        1. 디버깅 강화: 실행 전 실제 FFmpeg 커맨드를 로그로 출력하여 구문 오류 사전 파악.
        2. 스트림 복제(asplit): FFmpeg 7.1의 엄격한 'multiple outgoing edges' 에러 해결.
        3. 정규화: pan 대신 aformat을 사용하여 이스케이프 지옥 탈출.
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        # 1. 입력 스트림 전처리 및 규격 통일
        v_streams = []
        a_streams = []
        for p in clip_paths:
            inp = ffmpeg.input(p)
            v_streams.append(inp.video.filter('setsar', 1))
            # 믹싱 안정성을 위해 44.1k 모노로 통일 (pan 대신 aformat 사용)
            a_streams.append(
                inp.audio.filter('aresample', 44100).filter('aformat', channel_layouts='mono')
            )
        
        v_stream = v_streams[0]
        a_stream = a_streams[0]
        current_total_duration = scenes[0].duration

        # 2. 씬 연결 (XFade 및 Concat)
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

        # 3. [핵심] 오디오 사이드체인 및 믹싱 ✨
        if bgm_path and os.path.exists(bgm_path):
            # 목소리 스트림(a_stream)을 2개로 확실히 복제 (FFmpeg 7.1 규격)
            # asplit을 통해 각각 고유한 레이블을 가진 두 줄기의 스트림을 만듭니다.
            voice_trigger, voice_main = a_stream.filter_multi_output('asplit')
            
            bgm_node = (
                ffmpeg.input(bgm_path, stream_loop=-1)
                .audio.filter('aresample', 44100)
                .filter('aformat', channel_layouts='mono')
                .filter('volume', 0.15)
            )
            
            # sidechaincompress: voice_trigger를 사용하여 BGM을 압축
            ducked_bgm = ffmpeg.filter([bgm_node, voice_trigger], 'sidechaincompress', threshold=0.1, ratio=12)
            
            # amix: voice_main과 압축된 BGM을 최종 병합
            final_audio = ffmpeg.filter([voice_main, ducked_bgm], 'amix', inputs=2, duration='first')
        else:
            final_audio = a_stream

        # 4. 상세 디버깅 로그 추가 (실제 커맨드 확인용) ✨
        # 인코딩 시작 전, FFmpeg에 전달될 실제 필터 그래프 문자열을 로그에 남깁니다.
        out_spec = ffmpeg.output(
            v_stream, final_audio, output_path,
            vcodec='libx264', acodec='aac', preset='superfast',
            crf=23, threads=1, audio_bitrate='128k', ar='44100'
        ).overwrite_output()

        args = out_spec.compile()
        logger.info(f"🛠️ [FFmpeg-Debug] 실행 커맨드 상세: {' '.join(args)}")

        # 5. 실행
        logger.info(f"🚀 [Composer] 최종 인코딩 시작 (Duration: {current_total_duration:.2f}s)")
        try:
            out_spec.run(capture_stdout=True, capture_stderr=True)
            return output_path
        except ffmpeg.Error as e:
            # 에러 발생 시 stderr를 한글로 상세히 출력
            err_msg = e.stderr.decode('utf-8') if e.stderr else "상세 에러 로그 없음"
            logger.error(f"❌ [Composer] FFmpeg 실행 실패. 에러 내용:\n{err_log}")
            raise RuntimeError("영상 합성 중 FFmpeg 엔진 오류")
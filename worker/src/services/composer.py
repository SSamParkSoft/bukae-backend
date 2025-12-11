import ffmpeg
import os
import logging
from typing import List
from src.dtos import Scene

# 로거 설정 (Celery 로그 포맷과 통합됨)
logger = logging.getLogger(__name__)

class Composer:
    """
    여러 개의 씬(Scene) 영상 파일들을 하나의 최종 영상으로 합치는 역할을 담당합니다.
    FFmpeg의 xfade(영상 전환)와 acrossfade(오디오 전환) 필터를 사용하여 자연스러운 연결을 만듭니다.
    """

    def __init__(self, work_dir: str):
        self.work_dir = work_dir

    def _get_ffmpeg_transition(self, type_name: str, direction: str = None) -> str:
        """
        프론트엔드 트랜지션 타입 -> FFmpeg xfade 트랜지션 이름 변환
        
        FFmpeg xfade는 'slide', 'zoom' 같은 추상적인 이름을 받지 않고,
        'slideleft', 'circleopen' 같은 구체적인 이름을 요구합니다.
        """
        # 기본값 방어
        if not type_name or type_name == 'none':
            return 'fade'
            
        type_name = type_name.lower()
        direction = direction.lower() if direction else 'left' # 기본 방향

        # 1. Slide (밀어내기)
        if type_name == 'slide':
            # slideleft, slideright, slideup, slidedown
            return f"slide{direction}"
            
        # 2. Wipe (닦아내기)
        elif type_name == 'wipe':
            # wipeleft, wiperight, etc.
            return f"wipe{direction}"
            
        # 3. Zoom (확대/축소) -> FFmpeg xfade에는 zoom이 없으므로 유사한 효과 대체
        elif type_name == 'zoom':
            # circleopen: 원형으로 열리는 효과 (줌인 느낌)
            # circleclose: 원형으로 닫히는 효과 (줌아웃 느낌)
            return 'circleopen' 
            
        # 4. Rotate (회전) -> 시계방향/반시계방향 와이프 등으로 대체
        elif type_name == 'rotate':
            return 'hl' # horizontal low (대각선 등) 또는 radial
            
        # 그 외 알 수 없는 타입은 기본 fade 처리
        return 'fade'

    def concat_with_transitions(self, clip_paths: List[str], scenes: List[Scene], bgm_path: str = None) -> str:
        """
        [메인 함수] 개별 씬 영상들을 트랜지션 효과와 함께 이어 붙이고 BGM을 합성합니다.
        """
        output_path = os.path.join(self.work_dir, "final_result.mp4")
        
        if not clip_paths:
            logger.error("❌ [Composer] 합칠 영상 클립이 없습니다.")
            raise ValueError("No clips found")

        logger.info(f"🎬 [Composer] 최종 영상 합치기 시작 (클립 수: {len(clip_paths)}개)")
        logger.debug(f"   - BGM 경로: {bgm_path if bgm_path else '없음'}")

        # ----------------------------------------------------------------
        # 1. 입력 스트림 준비 (영상 & 오디오 분리)
        # ----------------------------------------------------------------
        # VideoEngine에서 'anullsrc(무음)'를 추가했으므로 모든 클립은 오디오 스트림을 가집니다.
        input_streams = [ffmpeg.input(p) for p in clip_paths]
        
        

        # 첫 번째 클립으로 초기화
        joined_video = input_streams[0].video
        joined_audio = input_streams[0].audio
        
        # offset: 두 번째 영상이 시작될 시간 (첫 번째 영상의 길이부터 시작)
        current_offset = scenes[0].duration
        
        # ----------------------------------------------------------------
        # 2. 트랜지션 루프 (Chaining Filters)
        # ----------------------------------------------------------------
        for i in range(1, len(input_streams)):
            next_video = input_streams[i].video
            next_audio = input_streams[i].audio
            curr_scene = scenes[i] # 현재 붙일 씬의 정보
            
            # 트랜지션 설정값 추출 및 변환
            raw_type = curr_scene.transition.type
            raw_dir = curr_scene.transition.direction
            
            # [변환] FFmpeg용 이름으로 변경 (예: slide -> slideleft)
            ffmpeg_trans_name = self._get_ffmpeg_transition(raw_type, raw_dir)
            
            trans_dur = curr_scene.transition.duration
            
            # 'none' 타입일 경우 처리
            if raw_type == 'none' or raw_type is None:
                ffmpeg_trans_name = 'fade'
                trans_dur = 0.0 # 겹치지 않음
            
            # [영상 처리 - xfade]
            # offset 시점부터 두 영상을 겹칩니다.
            # 겹치는 시간(trans_dur)만큼 전체 영상 길이는 줄어듭니다.
            xfade_offset = current_offset - trans_dur
            if xfade_offset < 0: xfade_offset = 0

            # 영상 필터 체이닝
            joined_video = ffmpeg.filter(
                [joined_video, next_video],
                'xfade',
                transition=ffmpeg_trans_name,
                duration=trans_dur,
                offset=xfade_offset
            )
            
            # [오디오 처리 - acrossfade]
            # 영상과 동일하게 오디오도 겹쳐줍니다. (싱크 유지 필수)
            joined_audio = ffmpeg.filter(
                [joined_audio, next_audio],
                'acrossfade',
                d=trans_dur,
                c1='tri', 
                c2='tri'
            )
            
            # 다음 씬을 위해 오프셋 갱신
            current_offset += (curr_scene.duration - trans_dur)

        # ----------------------------------------------------------------
        # 3. BGM 믹싱 (Background Music)
        # ----------------------------------------------------------------
        final_audio = joined_audio
        
        if bgm_path and os.path.exists(bgm_path):
            logger.info("   - BGM 믹싱 적용 중...")
            bgm_inp = ffmpeg.input(bgm_path, stream_loop=-1)
            bgm_inp = bgm_inp.filter('volume', 0.3)
            
            # amix: duration='first'로 영상 길이에 맞춤
            final_audio = ffmpeg.filter([joined_audio, bgm_inp], 'amix', inputs=2, duration='first')

        # ----------------------------------------------------------------
        # 4. 최종 출력 및 렌더링
        # ----------------------------------------------------------------
        try:
            logger.info("🚀 [Composer] 최종 렌더링 시작 (FFmpeg Merge)...")
            
            pipeline = ffmpeg.output(
                joined_video,
                final_audio,
                output_path,
                vcodec='libx264',
                acodec='aac',
                r=30,               # FPS 고정
                preset='ultrafast', # 속도 우선
                shortest=None
            )

            # 로그 캡처
            pipeline.run(overwrite_output=True, capture_stdout=True, capture_stderr=True)
            
            logger.info(f"✅ [Composer] 최종 영상 생성 완료: {output_path}")
            return output_path

        except ffmpeg.Error as e:
            # 상세 에러 로그 출력
            error_msg = e.stderr.decode('utf8') if e.stderr else "No stderr captured"
            logger.error(f"❌ [Composer] 최종 합치기 실패!")
            logger.error(f"--- FFmpeg Merge Log ---\n{error_msg}\n------------------------")
            raise RuntimeError(f"Composition Failed: {error_msg}")
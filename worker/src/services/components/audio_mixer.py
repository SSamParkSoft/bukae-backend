import os
import ffmpeg
from typing import Optional
from src.dtos import Scene
from src.logger import get_logger

class AudioMixer:
    """
    [오디오 믹싱 서비스]
    VideoEngine에서 분리된 오디오 처리 전담 컴포넌트입니다.
    - 배경음(BGM), 나레이션(TTS), 효과음(SFX) 합성
    - 비디오 원본 오디오 추출
    - 타임라인 정렬 및 패딩
    """

    def __init__(self):
        self.logger = get_logger(__name__)

    def mix(self, scene: Scene, voice_path: Optional[str], sfx_path: Optional[str], video_path: Optional[str], 
            trans_dur: float, half_trans: float, fallback_dur: float, voice_volume: float = 1.0) -> tuple[float, any]:
        """
        [오디오 믹싱 수행]
        
        Args:
            scene: 씬 데이터 (DTO)
            voice_path: 음성 파일 경로 (Nullable)
            sfx_path: 효과음 파일 경로 (Nullable)
            video_path: 비디오 파일 경로 (Nullable)
            trans_dur: 트랜지션 지속 시간
            half_trans: 트랜지션 오버랩 시간 (절반)
            fallback_dur: 오디오가 없을 경우 사용할 기본 씬 지속 시간
            voice_volume: 전체 나레이션 볼륨 조절 계수

        Returns:
            (actual_duration, audio_stream_node)
        """
        
        inputs = []
        max_duration = 0.0
        
        # [A] 비디오 오디오
        if video_path and scene.video and not scene.video.mute:
             try:
                 # 1. 오디오 스트림 유무 사전 검사 [New]
                 probe = ffmpeg.probe(video_path)
                 has_audio = any(stream.get('codec_type') == 'audio' for stream in probe.get('streams', []))
                 
                 if has_audio:
                     stream = ffmpeg.input(video_path)
                     # 비디오와 동일한 Trim 로직 적용
                     t_start = scene.video.trimStart
                     t_end = scene.video.trimEnd
                     stream = stream.audio.filter('atrim', start=t_start, end=t_end if t_end else 9999)
                     stream = stream.filter('asetpts', 'PTS-STARTPTS')
                     
                     if scene.video.loop:
                          stream = stream.filter('aloop', loop=-1, size=2e9, start=0)
                     
                     self.logger.info(f"📹 [오디오] 내장 오디오 사용: {os.path.basename(video_path)}")
                     inputs.append(stream)
                     # 비디오 오디오 길이는 scene.duration을 따라간다고 가정 (Loop때문에)
                     max_duration = max(max_duration, scene.duration)
                 else:
                     self.logger.info(f"🔇 [오디오] 해당 비디오에 오디오 트랙이 존재하지 않습니다 (무음 처리): {os.path.basename(video_path)}")
             except Exception as e:
                 self.logger.warning(f"⚠️ [오디오] 비디오 오디오 추출 실패: {e}")

        # [B] 나레이션 (TTS)
        if voice_path and os.path.exists(voice_path):
            probe = ffmpeg.probe(voice_path)
            v_dur = float(probe['format']['duration'])
            
            # 시작 시간 = 트랜지션 절반 + 사용자 설정 시작값
            v_start = (scene.voice.startTime if scene.voice else 0.0) + half_trans
            delay_ms = int(v_start * 1000)
            
            self.logger.info(f"🎤 [오디오] TTS: {os.path.basename(voice_path)} (시작: {v_start:.2f}s, 길이: {v_dur:.2f}s)")
            
            stream = (
                ffmpeg.input(voice_path)
                .filter('aformat', channel_layouts='stereo')
                .filter('adelay', f"{delay_ms}|{delay_ms}")
                .filter('volume', volume=voice_volume)
            )
            inputs.append(stream)
            max_duration = max(max_duration, v_start + v_dur)
            
        # [C] 효과음 (SFX)
        if sfx_path and os.path.exists(sfx_path) and scene.soundEffect and scene.soundEffect.enabled:
            probe = ffmpeg.probe(sfx_path)
            s_dur = float(probe['format']['duration'])
            
            s_start = scene.soundEffect.startTime + half_trans
            delay_ms = int(s_start * 1000)
            vol = scene.soundEffect.volume
            
            self.logger.info(f"🔔 [오디오] 효과음: {os.path.basename(sfx_path)} (시작: {s_start:.2f}s, 볼륨: {vol})")
            
            stream = (
                ffmpeg.input(sfx_path)
                .filter('aformat', channel_layouts='stereo')
                .filter('adelay', f"{delay_ms}|{delay_ms}")
                .filter('volume', volume=vol)
            )
            inputs.append(stream)
            max_duration = max(max_duration, s_start + s_dur)
            
        # [D] 믹싱 (Mixin)
        if not inputs:
            self.logger.warning(f"🔇 [오디오] 소스 없음. 무음 처리합니다. (길이: {fallback_dur}s)")
            actual_duration = max(fallback_dur, 3.0)
            audio = ffmpeg.input('anullsrc=r=44100:cl=stereo', f='lavfi', t=actual_duration)
        else:
            if len(inputs) == 1:
                mixed = inputs[0]
            else:
                bs_args = '1 ' * len(inputs)
                mixed = ffmpeg.filter(inputs, 'amix', inputs=len(inputs), duration='longest', weights=bs_args.strip())
            
            # 최종 길이 계산 (요청된 씬 길이 vs 오디오 길이)
            req_dur = scene.duration + trans_dur
            actual_duration = max(req_dur, max_duration)
            
            # 끝부분 무음 메꾸기
            audio = mixed.filter('apad', whole_dur=actual_duration)

        return actual_duration, audio

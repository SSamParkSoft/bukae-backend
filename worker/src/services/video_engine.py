import ffmpeg
import os
import hashlib
from typing import Optional

from src.dtos import Scene
from src.config import config
from src.logger import get_logger
from src.exceptions import RenderingError

# [New Components]
from src.services.components.audio_mixer import AudioMixer
from src.services.components.visual_renderer import VisualRenderer
from src.services.components.text_overlay import TextOverlayService
from src.services.components.ffmpeg_executor import FFmpegExecutor
from src.services.strategies.cpu import CpuStrategy
from src.services.strategies.gpu import GpuStrategy

class VideoEngine:
    """
    [영상 렌더링 엔진 (Orchestrator)]
    
    개별 씬 렌더링을 위한 오케스트레이터입니다.
    실제 로직은 각 하위 컴포넌트(Audio, Visual, Text, Executor)로 위임되어 있습니다.
    """

    DEFAULT_CANVAS_W = 1080
    DEFAULT_CANVAS_H = 1920

    def __init__(self, work_dir: str, task_id: str, target_fps: int = 30, resolution=None, background_color: str = "#000000"):
        self.work_dir = work_dir
        self.task_id = task_id
        self.target_fps = target_fps
        self.canvas_w = int(getattr(resolution, 'width', self.DEFAULT_CANVAS_W))
        self.canvas_h = int(getattr(resolution, 'height', self.DEFAULT_CANVAS_H))
        self.background_color = background_color or "#000000"
        self.logger = get_logger(__name__, job_id=task_id)
        
        if not os.path.exists(work_dir):
            os.makedirs(work_dir, exist_ok=True)

        # [Component Initialization]
        self.audio_mixer = AudioMixer()
        self.visual_renderer = VisualRenderer(
            self.canvas_w,
            self.canvas_h,
            target_fps=target_fps,
            background_color=self.background_color,
        )
        self.text_service = TextOverlayService(self.canvas_w, self.canvas_h)
        # Executor는 Task ID 로깅을 위해 매번 생성하거나 여기서 생성
        self.executor = FFmpegExecutor(task_id)

    def render_scene(self, scene: Scene, image_path: Optional[str], video_path: Optional[str] = None, voice_path: Optional[str] = None, sfx_path: Optional[str] = None, scene_index: int = 0, voice_volume: float = 1.0) -> str:
        """
        [렌더링 실행]
        1. 오디오 믹싱 (AudioMixer)
        2. 전략 선택 (GPU/CPU)
        3. 비디오 스트림 생성 (VisualRenderer)
        4. 자막 합성 (TextOverlayService)
        5. 실행 (FFmpegExecutor)
        """
        output_filename = f"scene_{scene.sceneId}.mp4"
        output_path = os.path.join(self.work_dir, output_filename)
        
        # 1. 리소스 유효성 검사
        if not image_path and not video_path:
             raise FileNotFoundError(f"씬 {scene.sceneId}: 렌더링할 시각 리소스(이미지/비디오)가 없습니다.")

        try:
            # 2. 메타데이터 추출 및 씬 길이(Duration) 동적 보정 [New]
            # 사용자가 올린 비디오가 요구된 씬 길이보다 짧으면(Loop=False 시), XFade 등의 뒤이은 필터에서 충돌이 납니다.
            actual_scene_duration = scene.duration
            if video_path and scene.video and not scene.video.loop:
                 try:
                     probe = ffmpeg.probe(video_path)
                     vid_dur = float(probe['format']['duration'])
                     trim_s = float(scene.video.trimStart or 0.0)
                     
                     if scene.video.trimEnd is not None:
                         trim_e = float(scene.video.trimEnd)
                         real_vid_dur = trim_e - trim_s
                     else:
                         real_vid_dur = vid_dur - trim_s
                     
                     if real_vid_dur < scene.duration:
                         self.logger.warning(f"⚠️ [Scene {scene.sceneId}] 비디오 실 길이({real_vid_dur:.2f}s)가 요구 씬 길이({scene.duration:.2f}s)보다 짧습니다. 씬 길이를 능동적으로 축소합니다.")
                         actual_scene_duration = real_vid_dur
                 except Exception as e:
                     self.logger.warning(f"⚠️ [Scene {scene.sceneId}] 비디오 프로브 실패. 원본 길이를 모릅니다. ({e})")
            
            # 씬 길이를 변경 (Composer가 XFade 계산 시 안전한 값을 쓰도록 만듭니다)
            scene.duration = actual_scene_duration

            # 3. 오디오 믹싱 (위임)
            is_none = scene.transition.type == 'none' if scene.transition else True
            trans_dur = 0.0 if is_none else (scene.transition.duration or 0.5)
            
            # Easing 경고는 Orchestrator 레벨에서 남길 수도 있고, 하위에서 처리 가능. 여기선 간단히 패스.
            if scene.transition and scene.transition.easing:
                 self.logger.warning(f"⚠️ [VideoEngine] 트랜지션 이징 '{scene.transition.easing}'은 미지원 (Linear 적용)")
            
            half_trans = trans_dur / 2
            
            # [AudioMixer Call]
            actual_duration, audio_stream = self.audio_mixer.mix(
                scene, voice_path, sfx_path, video_path, 
                trans_dur, half_trans, actual_scene_duration, voice_volume
            )

            # 4. 전략 선택 (Strategy Selection)
            if config.USE_GPU_ACCELERATION:
                gpu_id = self._get_gpu_id(self.task_id, scene_index)
                strategy = GpuStrategy(gpu_id)
                env_overrides = {
                    "CUDA_VISIBLE_DEVICES": str(gpu_id),
                    "BUKAE_GPU_ID": str(gpu_id),
                }
            else:
                strategy = CpuStrategy()
                env_overrides = None

            # 4. 비디오/이미지 스트림 생성 (VisualRenderer Call)
            if video_path and scene.video:
                video_stream = self.visual_renderer.prepare_video(video_path, scene.video, actual_duration, strategy)
            else:
                video_stream = self.visual_renderer.prepare_image(image_path, scene.image, actual_duration, strategy)
            
            # 5. 자막 합성 (TextOverlayService Call)
            if scene.text and scene.text.visible:
                video_stream = self.text_service.apply(video_stream, scene.text)

            # 6. 최종 실행 (Executor Call)
            self.logger.info(f"🎬 [렌더링 시작] 씬 {scene.sceneId} (길이: {actual_duration:.3f}초)")
            
            self.executor.run(
                video_stream,
                audio_stream,
                output_path,
                actual_duration,
                strategy,
                env_overrides=env_overrides,
            )

            scene.duration = actual_duration
            return output_path

        except ffmpeg.Error as e:
            # 에러 핸들링은 상위가 담당하거나 Executor가 던질 수 있음.
            # Executor가 RenderingError로 감싸서 던지지만, 혹시 모를 ffmpeg.Error 대비
            stderr = e.stderr.decode('utf8') if e.stderr else "상세 로그 없음"
            self.logger.error(f"❌ [렌더링 실패] 씬 ID: {scene.sceneId}\nFFmpeg 에러:\n{stderr}")
            raise RenderingError(
                f"씬 {scene.sceneId} 렌더링 중 오류가 발생했습니다.", 
                details={"sceneId": scene.sceneId, "stderr": stderr},
                original_exception=e
            )

    def _get_gpu_id(self, task_id: str, scene_index: int = 0) -> int:
        """
        [GPU 로드 밸런싱 최적화: Offset Round Robin]
        
        기존의 완전 랜덤 해시 방식은 한 작업 내에서도 동일 GPU가 중복 선택될 확률이 높았습니다. (60%)
        이를 개선하여, Task ID를 시작점(Offset)으로 잡고 씬 인덱스만큼 순차적으로 GPU를 할당합니다.
        
        효과: 한 작업 내에서 (가능한 한) 절대 GPU가 겹치지 않음을 보장합니다.
        예: GPU 8개, 씬 4개 -> 무조건 서로 다른 4개의 GPU 사용.
        """
        if not task_id: return 0
        
        # 1. Task ID를 시드(Seed)로 하여 "시작 GPU 번호"를 결정
        # 씬 인덱스를 섞지 않고, Task 단위로만 랜덤성을 부여
        task_hash = int(hashlib.md5(task_id.encode()).hexdigest(), 16)
        
        allowed_gpu_ids = config.GPU_ALLOWED_IDS or [0]
        gpu_count = len(allowed_gpu_ids)
        start_offset = task_hash % gpu_count
        
        # 2. 씬 인덱스만큼 순차 이동 (Round Robin)
        # 예: 시작점 2번, 씬 0->2, 씬 1->3, 씬 2->4 ...
        selected_gpu_index = (start_offset + scene_index) % gpu_count
        
        return allowed_gpu_ids[selected_gpu_index]

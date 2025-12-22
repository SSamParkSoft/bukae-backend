import logging
import time
from pydantic import ValidationError
from src.celery_app import app
from src.dtos import EncodingRequest 
from src.services.asset_manager import AssetManager
from src.services.video_engine import VideoEngine
from src.services.composer import Composer
from src.services.storage_service import StorageService
from src.services.notification import Notifier, JobStatus

logger = logging.getLogger(__name__)

@app.task(
    name='tasks.process_video', 
    bind=True, 
    max_retries=3, 
    default_retry_delay=30, # 재시도 간격을 조금 더 여유 있게 설정
    acks_late=True,         # 작업 완료 후 ack (중간에 워커가 죽으면 재시작)
    prefetch_multiplier=1   # 무거운 작업이므로 하나씩만 가져옴
)
def process_video(self, data: dict):
    start_time = time.perf_counter()
    task_id = "UNKNOWN"
    notifier = Notifier()
    asset_mgr = None

    try:
        # 1. 데이터 검증 (Schema Validation)
        try:
            request_dto = EncodingRequest(**data)
            task_id = request_dto.videoId
            logger.info(f"🎬 [Start] 영상 생성 작업 개시 - JobID: {task_id}")
        except ValidationError as ve:
            logger.error(f"❌ [Task] 파라미터 검증 오류: {ve}")
            return "INVALID_PAYLOAD"

        # 2. 인프라 준비
        notifier.send_status(task_id, JobStatus.STARTING, {"msg": "리소스 준비 중..."})
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir)
        composer = Composer(asset_mgr.work_dir)
        
        # 3. 전역 리소스(BGM) 처리
        bgm_path = None
        if request_dto.audio.bgm.enabled and request_dto.audio.bgm.url:
            notifier.progress(task_id, 5, "배경음악 다운로드 중...")
            bgm_path = asset_mgr.download_audio(request_dto.audio.bgm.url)

        # 4. 개별 씬 렌더링 (파이프라인 단계)
        clip_paths = []
        scenes = request_dto.scenes
        total_scenes = len(scenes)

        for idx, scene in enumerate(scenes):
            # 진행률 계산 (10% ~ 80% 구간 할당)
            progress = 10 + int((idx / total_scenes) * 70)
            notifier.progress(task_id, progress, f"장면 생성 중 ({idx + 1}/{total_scenes})")
            
            # [Download -> Render]
            img_path = asset_mgr.download_image(scene.image.url, idx)
            voice_path = None
            if scene.voice and scene.voice.enabled and scene.voice.url:
                voice_path = asset_mgr.download_voice(scene.voice.url, idx)
            
            # 씬 렌더링 (이제 scene.duration은 내부에서 업데이트됨)
            clip_path = video_engine.render_scene(scene, img_path, voice_path)
            clip_paths.append(clip_path)

        # 5. 최종 합성 (Composition)
        notifier.progress(task_id, 85, "최종 영상 합성 및 오디오 믹싱 중...")
        final_output_path = composer.concat_with_transitions(clip_paths, scenes, bgm_path)

        # 6. 결과물 클라우드 업로드
        notifier.progress(task_id, 95, "결과물 클라우드 업로드 중...")
        uploader = StorageService()
        public_url = uploader.upload(final_output_path, object_name=f"jobs/{task_id}/result.mp4")

        # 7. 성공 통지 및 메트릭 기록
        end_time = time.perf_counter()
        duration = end_time - start_time
        logger.info(f"✅ [Success] 작업 완료 - JobID: {task_id} (소요시간: {duration:.2f}s)")
        
        notifier.send_status(task_id, JobStatus.COMPLETED, {
            "videoUrl": public_url,
            "renderTimeSec": round(duration, 2)
        })
        return "SUCCESS"

    except Exception as e:
        # 에러 분석 및 재시도 결정
        logger.error(
            f"❌ [Task Error] JobID: {task_id} | Retry: {self.request.retries}/{self.max_retries} | Error: {str(e)}",
            exc_info=True
        )

        # 네트워크 문제 등 일시적 오류인 경우 재시도 (FFmpeg 에러 등은 재시도하지 않도록 분기 가능)
        if self.request.retries < self.max_retries:
            notifier.progress(task_id, -1, f"일시적 오류 발생. 재시도 중... ({self.request.retries + 1}회)")
            raise self.retry(exc=e)

        # 최종 실패 처리
        if task_id != "UNKNOWN":
            notifier.send_status(task_id, JobStatus.FAILED, {
                "error": str(e),
                "phase": "RUNTIME_ERROR"
            })
        raise e

    finally:
        # 어떤 상황에서도 임시 파일은 삭제하여 디스크 유실 방지
        if asset_mgr:
            asset_mgr.cleanup()
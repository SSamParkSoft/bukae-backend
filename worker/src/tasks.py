import logging
from pydantic import ValidationError
from src.celery_app import app
from src.dtos import EncodingRequest 
from src.services.asset_manager import AssetManager
from src.services.video_engine import VideoEngine
from src.services.composer import Composer
from src.services.storage_service import StorageService
from src.services.notification import Notifier

logger = logging.getLogger(__name__)

@app.task(name='tasks.process_video', bind=True, max_retries=3, default_retry_delay=10, acks_late=True)
def process_video(self, data: dict):
    task_id = "UNKNOWN"
    try:
        logger.info(f"📥 [Task] 메시지 수신 완료.")
        request_dto = EncodingRequest(**data)
        task_id = request_dto.videoId
        logger.info(f"🎬 [Start] 작업 시작 - JobID: {task_id}")
    except Exception as e:
        logger.error(f"❌ [Task] 파싱 오류: {e}")
        return "PARSING_FAILED"

    notifier = Notifier()
    asset_mgr = None 

    try:
        notifier.send_status(task_id, "PROCESSING", {"progress": 0, "msg": "작업을 시작합니다."})
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir)
        composer = Composer(asset_mgr.work_dir)
        
        # 1. 전역 리소스(BGM) 다운로드
        bgm_path = None
        if request_dto.audio.bgm.enabled and request_dto.audio.bgm.url:
            notifier.send_status(task_id, "PROCESSING", {"progress": 5, "msg": "배경음악 다운로드 중..."})
            bgm_path = asset_mgr.download_audio(request_dto.audio.bgm.url)

        # 2. 씬 렌더링 루프
        clip_paths = []
        total_scenes = len(request_dto.scenes)

        for idx, scene in enumerate(request_dto.scenes):
            progress = 10 + int((idx / total_scenes) * 70)
            notifier.send_status(task_id, "PROCESSING", {"progress": progress, "msg": f"장면 생성 중 ({idx + 1}/{total_scenes})..."})
            
            # [Step 1] 이미지 다운로드
            img_path = asset_mgr.download_image(scene.image.url, idx)
            
            # [Step 2] 씬별 음성 다운로드 (추가된 부분)
            voice_path = None
            if scene.voice and scene.voice.enabled and scene.voice.url:
                voice_path = asset_mgr.download_voice(scene.voice.url, idx)
            
            # [Step 3] 씬 영상 생성 (voice_path 전달 및 실제 길이 적용)
            clip_path = video_engine.render_scene(scene, img_path, voice_path)
            clip_paths.append(clip_path)

        # 3. 최종 합치기 (이제 각 scene.duration은 실제 음성 길이로 업데이트되어 있음)
        notifier.send_status(task_id, "PROCESSING", {"progress": 85, "msg": "최종 영상 합치는 중..."})
        final_output_path = composer.concat_with_transitions(clip_paths, request_dto.scenes, bgm_path)

        # 4. 업로드 및 완료 통지
        notifier.send_status(task_id, "PROCESSING", {"progress": 95, "msg": "클라우드 업로드 중..."})
        uploader = StorageService()
        public_url = uploader.upload(final_output_path, object_name=f"jobs/{task_id}/result.mp4")

        notifier.send_status(task_id, "COMPLETED", {"videoUrl": public_url})
        return "SUCCESS"

    except Exception as e:
        logger.error(
            f"❌ [Task Error] jobId={task_id}, retry={self.request.retries}/{self.max_retries}",
            exc_info=True
        )

        # 🔁 아직 재시도 가능하면 retry
        if self.request.retries < self.max_retries:
            raise self.retry(exc=e)

        # ❌ 최종 실패일 때만 FAILED 상태 전송
        if task_id != "UNKNOWN":
            notifier.send_status(
                task_id,
                "FAILED",
                {"error": str(e)}
            )

        raise  # ← 중요: return ❌, 반드시 raise

    finally:
        if asset_mgr:
            asset_mgr.cleanup()
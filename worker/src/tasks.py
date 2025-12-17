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

@app.task(name='tasks.process_video', bind=True, max_retries=3)
def process_video(self, data: dict):
    # ------------------------------------------------------------------
    # 1. 데이터 파싱
    # ------------------------------------------------------------------
    task_id = "UNKNOWN"
    
    try:
        logger.info(f"📥 [Task] 메시지 수신 완료.")
        request_dto = EncodingRequest(**data)
        
        task_id = request_dto.videoId
        logger.info(f"🎬 [Start] 작업 시작 - JobID: {task_id}")

    except ValidationError as e:
        logger.error(f"❌ [Task] 유효성 검사 실패: {e}")
        return "VALIDATION_FAILED"
    except Exception as e:
        logger.error(f"❌ [Task] 파싱 오류: {e}")
        return "PARSING_FAILED"

    # ------------------------------------------------------------------
    # 2. 서비스 초기화 (이후 로직은 기존과 100% 동일)
    # ------------------------------------------------------------------
    notifier = Notifier()
    asset_mgr = None 

    try:
        # 상태 업데이트: 작업 시작
        notifier.send_status(task_id, "PROCESSING", {"progress": 0, "msg": "작업을 시작합니다."})

        # 작업별 리소스 매니저 및 엔진 초기화
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir)
        composer = Composer(asset_mgr.work_dir)
        
        # ------------------------------------------------------------------
        # 3. 리소스 다운로드 (BGM)
        # ------------------------------------------------------------------
        bgm_path = None
        if request_dto.audio.bgm.enabled and request_dto.audio.bgm.url:
            notifier.send_status(task_id, "PROCESSING", {"progress": 5, "msg": "배경음악 다운로드 중..."})
            bgm_path = asset_mgr.download_audio(request_dto.audio.bgm.url)
            logger.info(f"🎵 [Task] BGM 준비 완료: {bgm_path}")

        # ------------------------------------------------------------------
        # 4. 씬 렌더링 (Loop)
        # ------------------------------------------------------------------
        clip_paths = []
        total_scenes = len(request_dto.scenes)
        
        logger.info(f"🎞️ [Task] 총 {total_scenes}개의 씬 렌더링을 시작합니다.")

        for idx, scene in enumerate(request_dto.scenes):
            # 진행률 계산 (10% ~ 80% 구간)
            progress = 10 + int((idx / total_scenes) * 70)
            status_msg = f"장면 생성 중 ({idx + 1}/{total_scenes})..."
            
            notifier.send_status(task_id, "PROCESSING", {"progress": progress, "msg": status_msg})
            
            # 4-1. 이미지 다운로드
            img_path = asset_mgr.download_image(scene.image.url, idx)
            
            # 4-2. 씬 영상 생성 (FFmpeg)
            clip_path = video_engine.render_scene(scene, img_path)
            clip_paths.append(clip_path)

        # ------------------------------------------------------------------
        # 5. 최종 합치기 (Composer)
        # ------------------------------------------------------------------
        notifier.send_status(task_id, "PROCESSING", {"progress": 85, "msg": "최종 영상 합치는 중..."})
        logger.info("🔗 [Task] 씬 결합 및 트랜지션 적용 시작...")
        
        final_output_path = composer.concat_with_transitions(clip_paths, request_dto.scenes, bgm_path)

        # ------------------------------------------------------------------
        # 6. 업로드 (Storage)
        # ------------------------------------------------------------------
        notifier.send_status(task_id, "PROCESSING", {"progress": 95, "msg": "클라우드 업로드 중..."})
        logger.info("☁️ [Task] 결과물 업로드 시작...")
        
        uploader = StorageService()
        storage_path = f"jobs/{task_id}/result.mp4" 
        
        public_url = uploader.upload(final_output_path, object_name=storage_path)

        # ------------------------------------------------------------------
        # 7. 완료 통지
        # ------------------------------------------------------------------
        logger.info(f"🎉 [Task] 작업 완료! 결과 URL: {public_url}")
        notifier.send_status(task_id, "COMPLETED", {"videoUrl": public_url})
        
        return "SUCCESS"

    except Exception as e:
        # ------------------------------------------------------------------
        # 8. 에러 처리 (Global Catch)
        # ------------------------------------------------------------------
        error_msg = str(e)
        logger.error(f"❌ [Task Error] 작업 처리 중 실패 (Job: {task_id}): {error_msg}", exc_info=True)
        
        if task_id != "UNKNOWN":
            notifier.send_status(task_id, "FAILED", {"error": error_msg})
        
        return "FAILED"
    
    finally:
        # ------------------------------------------------------------------
        # 9. 임시 파일 정리 (Cleanup)
        # ------------------------------------------------------------------
        if asset_mgr:
            logger.info("🧹 [Task] 임시 리소스 정리 중...")
            asset_mgr.cleanup()
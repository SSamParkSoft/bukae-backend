from src.celery_app import app
from src.dtos import VideoRequest
from src.services.asset_manager import AssetManager
from src.services.video_engine import VideoEngine
from src.services.composer import Composer
from src.services.storage_service import StorageService
from src.services.notification import Notifier
import time

# task 이름은 명시적으로 지정하는 것이 좋음
@app.task(name='tasks.process_video', bind=True, max_retries=3)
def process_video(self, data: dict):
    """
    Java로부터 수신한 메시지 구조:
    {
       "jobId": "...",
       "userId": "...",
       "payload": { ... VideoEncodingRequestDto ... }
    }
    """
    
    # 1. 메시지 파싱
    try:
        # [수정 전] payload = data.get('payload')
        # [수정 후] Java가 DTO를 통째로 보냈으므로 data 자체가 payload임
        # 하지만 혹시 모르니 data가 dict인지 확인
        
        print(f"📥 Received Data: {data}") # 디버깅용 로그

        # data 자체가 VideoRequest 구조와 일치하므로 바로 언패킹
        request_dto = VideoRequest(**data) 
        task_id = request_dto.videoId
        
    except Exception as e:
        print(f"❌ Validation Error: {e}")
        return "VALIDATION_FAILED"

    notifier = Notifier()
    asset_mgr = None
    
    print(f"🎬 [Start] Job: {task_id} / Title: {request_dto.videoTitle}")
    notifier.send_status(task_id, "PROCESSING", {"progress": 0, "msg": "Worker received task"})

    try:
        # 2. 작업 공간 및 서비스 초기화
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir)
        composer = Composer(asset_mgr.work_dir)
        
        # 3. 리소스 다운로드 (BGM)
        bgm_path = None
        if request_dto.audio.bgm.enabled and request_dto.audio.bgm.url:
            notifier.send_status(task_id, "PROCESSING", {"progress": 10, "msg": "Downloading audio..."})
            bgm_path = asset_mgr.download_audio(request_dto.audio.bgm.url)

        # 4. 씬 렌더링 (병렬 or 순차)
        clip_paths = []
        total_scenes = len(request_dto.scenes)
        
        for idx, scene in enumerate(request_dto.scenes):
            # 진행률: 20% ~ 80% 구간
            progress = 20 + int((idx / total_scenes) * 60)
            notifier.send_status(task_id, "PROCESSING", {"progress": progress, "msg": f"Rendering scene {idx + 1}/{total_scenes}"})
            
            # 이미지 다운로드
            img_path = asset_mgr.download_image(scene.image.url, idx)
            
            # 씬 영상 생성 (FFmpeg)
            clip_path = video_engine.render_scene(scene, img_path)
            clip_paths.append(clip_path)

        # 5. 최종 합치기 (Transition + Audio)
        notifier.send_status(task_id, "PROCESSING", {"progress": 85, "msg": "Composing final video..."})
        final_output_path = composer.concat_with_transitions(clip_paths, request_dto.scenes, bgm_path)

        # 6. 업로드 (Supabase)
        notifier.send_status(task_id, "PROCESSING", {"progress": 95, "msg": "Uploading result..."})
        uploader = StorageService()
        s3_key = f"outputs/{task_id}/result.mp4"
        public_url = uploader.upload(final_output_path, s3_key)

        # 7. 완료 통지
        notifier.send_status(task_id, "COMPLETED", {"videoUrl": public_url})
        print(f"✅ [Success] Job {task_id} Finished.")
        return "SUCCESS"

    except Exception as e:
        print(f"❌ [Error] Job {task_id}: {str(e)}")
        # 실패 상태 전송
        notifier.send_status(task_id, "FAILED", {"error": str(e)})
        
        # 일시적 오류(네트워크 등)라면 재시도
        # raise self.retry(exc=e, countdown=10)
        return "FAILED"
    
    finally:
        # 임시 파일 정리
        if asset_mgr:
            asset_mgr.cleanup()
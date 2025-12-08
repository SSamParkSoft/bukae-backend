from src.celery_app import app
from src.dtos import VideoRequest
from src.services.asset_manager import AssetManager
from src.services.video_engine import VideoEngine
from src.services.composer import Composer
from src.services.storage_service import StorageService
from src.services.notification import Notifier

@app.task(name='tasks.process_video', bind=True, max_retries=3)
def process_video(self, data: dict):
    try:
        req = VideoRequest(**data)
        task_id = req.videoId
    except Exception as e:
        print(f"❌ JSON Error: {e}")
        return "VALIDATION_ERROR"

    notifier = Notifier()
    asset_mgr = AssetManager(task_id)
    
    print(f"🎬 Processing: {req.videoTitle} ({task_id})")
    notifier.send_status(task_id, "PROCESSING", {"progress": 5, "msg": "Ready"})

    try:
        # 2. Setup
        engine = VideoEngine(asset_mgr.work_dir)
        composer = Composer(asset_mgr.work_dir)
        
        # 3. BGM Download
        bgm_path = None
        if req.audio.bgm.enabled and req.audio.bgm.url:
            bgm_path = asset_mgr.download_audio(req.audio.bgm.url)

        # 4. Scene Rendering Loop
        clip_paths = []
        total_scenes = len(req.scenes)
        
        for idx, scene in enumerate(req.scenes):
            # Progress Update
            pct = 10 + int((idx / total_scenes) * 60)
            notifier.send_status(task_id, "PROCESSING", {"progress": pct})
            
            # Download Image
            img_path = asset_mgr.download_image(scene.image.url, idx)
            
            # Render Single Scene (Image + Text + Fit)
            clip_path = engine.render_scene(scene, img_path)
            clip_paths.append(clip_path)

        # 5. Composition (Transitions)
        notifier.send_status(task_id, "PROCESSING", {"progress": 80, "msg": "Merging..."})
        final_path = composer.concat_with_transitions(clip_paths, req.scenes, bgm_path)

        # 6. Upload
        notifier.send_status(task_id, "PROCESSING", {"progress": 95, "msg": "Uploading..."})
        uploader = StorageService()
        s3_key = f"shorts/{task_id}/result.mp4"
        public_url = uploader.upload(final_path, s3_key)

        # 7. Complete
        notifier.send_status(task_id, "COMPLETED", {"videoUrl": public_url})
        return "SUCCESS"

    except Exception as e:
        print(f"❌ Error: {e}")
        notifier.send_status(task_id, "FAILED", {"error": str(e)})
        raise self.retry(exc=e, countdown=5)
        
    finally:
        asset_mgr.cleanup()
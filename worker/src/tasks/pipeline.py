import os
import time
from celery.exceptions import SoftTimeLimitExceeded

from src.config import config
from src.dtos import EncodingRequest
from src.services.asset_manager import AssetManager
from src.services.video_engine import VideoEngine
from src.services.composer import Composer
from src.services.storage_service import StorageService
from src.services.notification import JobStatus
from src.logger import get_logger
from src.exceptions import WorkerError

# 순환 참조 방지를 위해 update_status_task는 임포트하지 않고, 
# 각 워크플로우에서 주입받거나, pipeline 내부에서 task name string으로 호출(send_task)하는 방식 고려.
# 하지만 여기서는 단순하게 common helper로 status update 함수 자체를 인자로 받거나
# pipeline이 celery app에 의존하지 않도록 설계하는 것이 좋음.
# 일단 pipeline 안에서 status update를 하려면 app이 필요하므로, 
# status update 로직을 분리하거나 task instance를 넘겨받아야 함.

def execute_video_pipeline(task_instance, task_id: str, request_dto: EncodingRequest, task_logger, status_updater):
    """
    [Core Pipeline] 공통 영상 렌더링 로직
    다운로드 -> 렌더링 -> 합성 -> 업로드
    
    :param task_instance: Celery Task 인스턴스 (self)
    :param task_id: 영상 ID (Job ID)
    :param request_dto: 인코딩 요청 데이터
    :param task_logger: 로거
    :param status_updater: 상태 업데이트 콜백 함수 (func(task_id, status, msg, progress, url, error))
    """
    start_time = time.perf_counter()
    asset_mgr = None

    try:
        # 1. 초기 알림
        status_updater(task_id, JobStatus.PROCESSING.value, "리소스 확보 및 작업 환경 구축 중", 5)

        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir, task_id=task_id)
        composer = Composer(asset_mgr.work_dir, task_id=task_id)

        # 2. 전역 리소스(BGM) 다운로드
        bgm_path = None
        bgm_conf = request_dto.audio.bgm
        if bgm_conf and bgm_conf.enabled and bgm_conf.url:
             task_logger.info(f"🎵 [Resource] BGM 다운로드: {bgm_conf.url}")
             bgm_path = asset_mgr.download_audio(bgm_conf.url)

        # 3. 개별 씬 렌더링 루프
        clip_paths = []
        scenes = request_dto.scenes
        total_scenes = len(scenes)

        for idx, scene in enumerate(scenes):
            progress = 10 + int((idx / total_scenes) * 75)
            status_updater(task_id, JobStatus.PROCESSING.value, f"장면 생성 중 ({idx + 1}/{total_scenes})", progress)

            # [멱등성 체크]
            expected_clip_name = f"scene_{scene.sceneId}.mp4" 
            potential_path = os.path.join(asset_mgr.work_dir, expected_clip_name)
            
            if os.path.exists(potential_path):
                task_logger.info(f"⏭️ [Skip] 기존 클립 재사용: {expected_clip_name}")
                clip_paths.append(potential_path)
                continue

            # 리소스 다운로드 (Null Safety)
            img_path = asset_mgr.download_image(scene.image.url, idx) if scene.image and scene.image.url else None
            
            # Voice
            voice_path = None
            if scene.voice and scene.voice.url:
                 voice_path = asset_mgr.download_voice(scene.voice.url, idx)
            
            # Video (User Edit)
            video_path = None
            if scene.video and scene.video.url:
                 video_path = asset_mgr.download_video(scene.video.url, idx)

            # SFX
            sfx_path = None
            if scene.soundEffect and scene.soundEffect.enabled and scene.soundEffect.url:
                 sfx_path = asset_mgr.download_sound_effect(scene.soundEffect.url, idx)

            # 렌더링
            # Validation: VideoEngine 내부에서 Image/Video 둘 다 없으면 에러 발생시킴
            clip_path = video_engine.render_scene(scene, img_path, video_path, voice_path, sfx_path)
            clip_paths.append(clip_path)

        # 4. 최종 합성
        status_updater(task_id, JobStatus.PROCESSING.value, "최종 영상 합성 및 오디오 믹싱 중", 85)
        
        playback_speed = request_dto.renderSettings.playbackSpeed
        bgm_vol = request_dto.audio.bgm.volume if request_dto.audio.bgm else 0.3
        
        final_output_path = composer.concat_with_transitions(
            clip_paths, scenes, bgm_path, bgm_volume=bgm_vol, playback_speed=playback_speed
        )

        # 5. 업로드
        status_updater(task_id, JobStatus.PROCESSING.value, "최종 결과물 서버 업로드 중", 95)
        uploader = StorageService(task_id=task_id)
        public_url = uploader.upload(final_output_path, object_name=f"jobs/{task_id}/result.mp4")

        # 6. 완료 처리
        duration = time.perf_counter() - start_time
        task_logger.info(f"✅ [완료] 영상 생성 성공 ({duration:.2f}s)")
        status_updater(task_id, JobStatus.COMPLETED.value, "영상 생성 완료", 100, video_url=public_url)
        
        return "SUCCESS"

    except SoftTimeLimitExceeded:
        error_msg = "인코딩 허용 시간 초과 (Soft Timeout)"
        task_logger.error(f"⚠️ [Timeout] {error_msg}")
        status_updater(task_id, JobStatus.FAILED.value, error_msg, error_msg=error_msg)
        raise

    except WorkerError as we:
        task_logger.error(f"❌ [WorkerError] {we.message}", extra={"details": we.to_dict()})
        
        if not we.retryable:
             status_updater(task_id, JobStatus.FAILED.value, f"작업 실패: {we.message}", error_msg=we.message)
             return "FAILED"
        
        current_retry = task_instance.request.retries
        task_logger.info(f"🔄 [Retry] 재시도 ({current_retry + 1}/{task_instance.max_retries})")
        
        if current_retry >= task_instance.max_retries:
            status_updater(task_id, JobStatus.FAILED.value, "최종 작업 실패 (재시도 초과)", error_msg=we.message)
            
        raise task_instance.retry(exc=we, countdown=2 ** current_retry)

    except Exception as e:
        task_logger.error(f"❌ [Unknown Error] {str(e)}", exc_info=True)
        if task_instance.request.retries >= task_instance.max_retries:
            status_updater(task_id, JobStatus.FAILED.value, "최종 작업 실패 (System Error)", error_msg=str(e))
        raise task_instance.retry(exc=e)

    finally:
        if asset_mgr:
            asset_mgr.cleanup()

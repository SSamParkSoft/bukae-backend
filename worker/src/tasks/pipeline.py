import os
import time
import concurrent.futures
from celery.exceptions import SoftTimeLimitExceeded

from src.config import config
from src.dtos import EncodingRequest
from src.services.asset_manager import AssetManager
from src.services.video_engine import VideoEngine
from src.services.composer import Composer
from src.services.storage_service import StorageService
from src.services.notification import JobStatus
from src.exceptions import WorkerError

# 아키텍처 메모
# 순환 참조(Circular Import) 방지를 위해 update_status_task를 직접 임포트하지 않고
# 의존성 주입(Dependency Injection) 방식으로 status_updater 콜백을 전달받아 사용합니다.

def execute_video_pipeline(task_instance, task_id: str, request_dto: EncodingRequest, task_logger, status_updater):
    """
    영상 렌더링 파이프라인
    다운로드 -> 렌더링 -> 합성 -> 업로드 과정을 순차적으로 수행합니다.
    """
    start_time = time.perf_counter()
    asset_mgr = None

    try:
        # 1. 초기 알림
        status_updater(task_id, JobStatus.PROCESSING.value, "리소스 확보 및 작업 환경 구축 중", 5)

        render_settings = request_dto.renderSettings
        target_fps = render_settings.fps
        background_color = render_settings.backgroundColor or "#000000"
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(
            asset_mgr.work_dir,
            task_id=task_id,
            target_fps=target_fps,
            resolution=render_settings.resolution,
            background_color=background_color,
        )
        composer = Composer(
            asset_mgr.work_dir,
            task_id=task_id,
            target_fps=target_fps,
            output_format=render_settings.outputFormat,
            codec=render_settings.codec,
            bitrate=render_settings.bitrate,
        )

        # 2. 전역 리소스(BGM) 다운로드
        bgm_path = None
        bgm_conf = request_dto.audio.bgm
        if bgm_conf and bgm_conf.enabled and bgm_conf.url:
             task_logger.info(f"🎵 [Resource] BGM 다운로드: {bgm_conf.url}")
             bgm_path = asset_mgr.download_audio(bgm_conf.url)

        # 3. 개별 씬 렌더링 루프 (Parallel vs Sequential)
        scenes = request_dto.scenes
        total_scenes = len(scenes)
        clip_paths = [None] * total_scenes
        
        # 전역 나레이션 볼륨 추출 (기본값 1.0)
        global_voice_vol = request_dto.audio.voice.volume if request_dto.audio.voice else 1.0
        
        # 단일 씬 처리 헬퍼 함수 (다운로드 -> 렌더링)
        def process_one_scene(idx, scene):
            # 멱등성 체크: 이미 생성된 클립이 있으면 재사용
            expected_clip_name = f"scene_{scene.sceneId}.mp4" 
            potential_path = os.path.join(asset_mgr.work_dir, expected_clip_name)
            
            if os.path.exists(potential_path):
                task_logger.info(f"⏭️ [Skip] 기존 클립 재사용: {expected_clip_name}")
                return potential_path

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

            # 렌더링 (scene_index 전달 -> GPU 분산)
            return video_engine.render_scene(scene, img_path, video_path, voice_path, sfx_path, scene_index=idx, voice_volume=global_voice_vol)

        # 실행 전략 (병렬 vs 순차)
        if config.USE_GPU_ACCELERATION:
            # Parallel Execution (GPU Mode)
            concurrency = config.SCENE_CONCURRENCY
            task_logger.info(f"🏎️ [Parallel] GPU 가속 모드 시작 (Concurrency: {concurrency})")
            
            with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as executor:
                # Future -> Index 매핑
                future_to_idx = {executor.submit(process_one_scene, i, s): i for i, s in enumerate(scenes)}
                
                completed_cnt = 0
                for future in concurrent.futures.as_completed(future_to_idx):
                    idx = future_to_idx[future]
                    try:
                        result_path = future.result()
                        clip_paths[idx] = result_path
                        
                        completed_cnt += 1
                        progress = 10 + int((completed_cnt / total_scenes) * 75)
                        status_updater(task_id, JobStatus.PROCESSING.value, f"장면 병렬 생성 중 ({completed_cnt}/{total_scenes})", progress)
                    except Exception as exc:
                        task_logger.error(f"❌ [Scene {idx}] 렌더링 실패: {exc}")
                        raise exc
        else:
            # Sequential Execution (CPU Mode - Stable)
            task_logger.info("🐢 [Sequential] CPU 안정 모드 시작")
            for idx, scene in enumerate(scenes):
                progress = 10 + int((idx / total_scenes) * 75)
                status_updater(task_id, JobStatus.PROCESSING.value, f"장면 순차 생성 중 ({idx + 1}/{total_scenes})", progress)
                
                clip_paths[idx] = process_one_scene(idx, scene)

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
        public_url = uploader.upload(
            final_output_path,
            object_name=f"jobs/{task_id}/result.{composer.output_format}",
        )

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
            
        # [Retry Policy] 지수 백오프 시간 대폭 상향 (30s, 60s, 120s...)
        # 외부 리소스 다운로드 실패나 일시적 서버 부하는 단 몇 초만에 해결되지 않음
        backoff = 30 * (2 ** current_retry)
        raise task_instance.retry(exc=we, countdown=backoff)

    except Exception as e:
        task_logger.error(f"❌ [Unknown Error] {str(e)}", exc_info=True)
        if task_instance.request.retries >= task_instance.max_retries:
            status_updater(task_id, JobStatus.FAILED.value, "최종 작업 실패 (System Error)", error_msg=str(e))
        raise task_instance.retry(exc=e)

    finally:
        if asset_mgr:
            asset_mgr.cleanup()

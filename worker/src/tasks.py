import logging
import time
import os
from celery.exceptions import SoftTimeLimitExceeded
from pydantic import ValidationError

from src.celery_app import app
from src.config import config
from src.dtos import VideoJobPayload, EncodingRequest
from src.services.asset_manager import AssetManager
from src.services.video_engine import VideoEngine
from src.services.composer import Composer
from src.services.storage_service import StorageService
from src.services.notification import JobStatus, Notifier
from src.logger import get_logger
from src.exceptions import (
    InvalidPayloadError, 
    AssetDownloadError, 
    RenderingError, 
    CompositionError, 
    UploadError,
    WorkerError
)

# 로거 설정 (이제 각 태스크 내부에서 get_logger로 생성하거나 전역 로거 사용)
logger = get_logger(__name__)

# ---------------------------------------------------------------------------
# [Light Task] 상태 업데이트 전용 (worker-light 전용 프로세스)
# ---------------------------------------------------------------------------
@app.task(name='tasks.update_status', bind=True, max_retries=5)
def update_status_task(self, payload: dict):
    """
    [리팩토링 의도: 분산 통신 위임]
    worker-light가 이 태스크를 가로채서 실행합니다. 
    Heavy 워커가 인코딩 중일 때 네트워크 I/O 병목이 발생하지 않도록 
    실제 RabbitMQ 익스체인지 발행(Publish) 로직만 독립적으로 수행합니다.
    """
    try:
        notifier = Notifier()
        notifier.execute_send(payload)
    except Exception as e:
        logger.error(f"🚨 [알림 전송 실패] 재시도 중... 사유: {e}", exc_info=True)
        # 5초 간격으로 최대 5번 재시도하여 Java 백엔드와의 동기화 보장
        raise self.retry(exc=e, countdown=5)

# ---------------------------------------------------------------------------
# [Heavy Task] 영상 생성 메인 파이프라인 (worker-heavy 전용 프로세스)
# ---------------------------------------------------------------------------
@app.task(
    name='tasks.process_video', 
    bind=True, 
    max_retries=3, 
    default_retry_delay=60,
    acks_late=True,
    prefetch_multiplier=1
)
def process_video(self, data: dict):
    """
    [영상 제작 마스터 파이프라인]
    
    운영 전략:
    1. 데이터 유연성: Java에서 껍데기(Wrapper) 없이 데이터를 보내도 자동으로 탐지하여 파싱함.
    2. 내부 위임: 모든 상태 알림은 'python.internal.status.queue'로 던져 Light 워커가 처리하도록 함.
    3. 멱등성: 재시도 시 이미 로컬 디스크에 존재하는 mp4 클립은 인코딩을 생략하여 CPU 자원 보호.
    """
    start_time = time.perf_counter()
    task_id = "UNKNOWN"
    asset_mgr = None
    
    # 초기 로거 (task_id 파싱 전)
    task_logger = get_logger(__name__, job_id="INIT")

    # [핵심 리팩토링] 상태 업데이트 위임 헬퍼 함수
    def dispatch_status(status: str, detail_msg: str, progress: int = 0, video_url: str = None, error_msg: str = None):
        """
        알림 요청을 내부 큐로 전송합니다. 
        직접 Java 큐에 넣지 않고 위임함으로써 Java 리스너와의 가로채기(Contention) 장애를 방지합니다.
        """
        update_payload = {
            "jobId": task_id,
            "status": status,
            "msg": detail_msg,
            "progress": progress,
            "videoUrl": video_url,
            "error": error_msg
        }
        update_status_task.apply_async(
            args=[update_payload],
            queue='python.internal.status.queue'
        )

    try:
        # ---------------------------------------------------------
        # 1. 데이터 검증 및 유연한 파싱 (Java Payload 대응 ✨)
        # ---------------------------------------------------------
        try:
            # Java에서 'encodingRequest'라는 키로 감싸서 보냈는지 확인
            if "encodingRequest" in data:
                root_payload = VideoJobPayload(**data)
                request_dto = root_payload.encodingRequest
            else:
                # 감싸지 않고 알맹이 데이터만 바로 보낸 경우 (현재 장애 발생 지점 해결)
                request_dto = EncodingRequest(**data)
            
            
            task_id = request_dto.videoId
            # task_id가 확보되었으므로 구조화된 로거로 교체
            task_logger = get_logger(__name__, job_id=task_id)
            task_logger.info(f"🎬 [시작] 영상 생성 작업 개시 - 영상ID: {task_id}")
            
        except ValidationError as ve:
            # 스키마 오류는 재시도해도 해결되지 않으므로 Fatal로 간주
            # job_id가 없을 수도 있으니 가능한 범위 내에서 로깅
            logger.error(f"❌ [데이터 규격 오류] 파싱 실패. 원인: {ve}", exc_info=True)
            return "INVALID_PAYLOAD"

        # ---------------------------------------------------------
        # 2. 인프라 준비 및 초기 알림
        # ---------------------------------------------------------
        dispatch_status(JobStatus.PROCESSING.value, "리소스 확보 및 작업 환경 구축 중", 5)
        
        
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir, task_id=task_id)
        composer = Composer(asset_mgr.work_dir, task_id=task_id)
        
        # 3. 전역 리소스(BGM) 다운로드
        bgm_path = None
        if request_dto.audio.bgm.enabled and request_dto.audio.bgm.url:
            bgm_path = asset_mgr.download_audio(request_dto.audio.bgm.url)

        # ---------------------------------------------------------
        # 4. 개별 씬 렌더링 루프 (멱등성 로직 탑재)
        # ---------------------------------------------------------
        clip_paths = []
        scenes = request_dto.scenes
        total_scenes = len(scenes)

        for idx, scene in enumerate(scenes):
            progress = 10 + int((idx / total_scenes) * 75)
            dispatch_status(JobStatus.PROCESSING.value, f"장면 생성 중 ({idx + 1}/{total_scenes})", progress)
            
            # [멱등성 체크] 이전 시도에서 이미 생성된 클립이 있다면 건너뜀 (CPU 보호)
            expected_clip_name = f"scene_{scene.sceneId}.mp4" 
            potential_path = os.path.join(asset_mgr.work_dir, expected_clip_name)
            
            
            if os.path.exists(potential_path):
                task_logger.info(f"⏭️ [건너뛰기] 기존 클립 재사용: {expected_clip_name}")
                clip_paths.append(potential_path)
                continue

            # 에셋 다운로드 및 렌더링
            img_path = asset_mgr.download_image(scene.image.url, idx)
            voice_path = asset_mgr.download_voice(scene.voice.url, idx) if scene.voice and scene.voice.url else None
            
            # VideoEngine: 자막 개행 및 좌표 보정이 완료된 엔진 호출
            clip_path = video_engine.render_scene(scene, img_path, voice_path)
            clip_paths.append(clip_path)

        # ---------------------------------------------------------
        # 5. 최종 합성 및 오디오 믹싱
        # ---------------------------------------------------------
        dispatch_status(JobStatus.PROCESSING.value, "최종 영상 합성 및 오디오 믹싱 중", 85)
        final_output_path = composer.concat_with_transitions(clip_paths, scenes, bgm_path)

        # ---------------------------------------------------------
        # 6. 결과물 클라우드 업로드
        # ---------------------------------------------------------
        dispatch_status(JobStatus.PROCESSING.value, "최종 결과물 서버 업로드 중", 95)
        uploader = StorageService(task_id=task_id)
        public_url = uploader.upload(final_output_path, object_name=f"jobs/{task_id}/result.mp4")

        # ---------------------------------------------------------
        # 7. 성공 결과 보고
        # ---------------------------------------------------------
        duration = time.perf_counter() - start_time
        task_logger.info(f"✅ [성공] 영상 생성 완료 - 영상ID: {task_id} (소요시간: {duration:.2f}초)")
        
        dispatch_status(JobStatus.COMPLETED.value, "영상 생성 완료", 100, video_url=public_url)
        return "SUCCESS"

    except SoftTimeLimitExceeded:
        error_msg = "인코딩 허용 시간 초과 (Soft Timeout)"
        task_logger.error(f"⚠️ [타임아웃] 영상ID: {task_id}")
        dispatch_status(JobStatus.FAILED.value, error_msg, error_msg=error_msg)
        raise 

    except WorkerError as we:
        # [Custom Exception Handling]
        # 에러 코드와 로깅용 상세 데이터를 포함하여 구조화된 로그 기록
        error_context = we.to_dict()
        task_logger.error(f"❌ [작업 실패] {we.__class__.__name__}: {we.message}", extra={"original_extra": error_context})
        
        # 1. 재시도 불가능한 에러 (Fatal)
        if not we.retryable:
             task_logger.warning(f"⛔ [중단] 재시도 불가능한 에러 발생 (Code: {we.code.value})")
             dispatch_status(
                 JobStatus.FAILED.value, 
                 f"작업 실패: {we.message}", 
                 error_msg=we.message
             )
             # Celery 재시도 루프를 끊고 즉시 실패 처리
             return "FAILED"
        
        # 2. 재시도 가능한 에러 (Retryable)
        current_retry = self.request.retries
        task_logger.info(f"🔄 [재시도] 일시적 오류 감지. 재시도 예정 ({current_retry + 1}/{self.max_retries})")

        if current_retry >= self.max_retries:
            dispatch_status(JobStatus.FAILED.value, "최종 작업 실패 (재시도 초과)", error_msg=we.message)
            
        # Backoff 전략으로 재시도
        raise self.retry(exc=we, countdown=2 ** current_retry)

    except Exception as e:
        # [Fallback Handling]
        task_logger.error(f"❌ [미분류 에러] 영상ID: {task_id} | 재시도: {self.request.retries}/{self.max_retries} | 사유: {str(e)}", exc_info=True)
        
        if self.request.retries >= self.max_retries:
            dispatch_status(JobStatus.FAILED.value, "최종 작업 실패 (System Error)", error_msg=str(e))
        
        raise self.retry(exc=e)

    finally:
        # ---------------------------------------------------------
        # 8. 자원 해제 (Cleanup)
        # ---------------------------------------------------------
        if asset_mgr:
            asset_mgr.cleanup()
            if 'task_logger' in locals():
                task_logger.info(f"🧹 [정리] 임시 디렉토리 삭제 완료. 영상ID: {task_id}")
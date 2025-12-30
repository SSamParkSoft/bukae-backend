import logging
import time
import os
from celery.exceptions import SoftTimeLimitExceeded
from pydantic import ValidationError

from src.celery_app import app
from src.config import config
from src.dtos import VideoJobPayload
from src.services.asset_manager import AssetManager
from src.services.video_engine import VideoEngine
from src.services.composer import Composer
from src.services.storage_service import StorageService
from src.services.notification import JobStatus, Notifier

# 로거 설정
logger = logging.getLogger(__name__)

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
        logger.error(f"🚨 [알림 전송 실패] 재시도 중... 사유: {e}")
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
    1. 내부 위임: 모든 상태 알림은 'python.internal.status.queue'로 던져 Light 워커가 처리하도록 함.
    2. 멱등성: 재시도 시 이미 로컬 디스크에 존재하는 mp4 클립은 인코딩을 생략하여 CPU 자원 보호.
    3. 장애 복구: FFmpeg 에러 시 임시 파일을 즉시 정리하고 상태를 기록함.
    """
    start_time = time.perf_counter()
    task_id = "UNKNOWN"
    asset_mgr = None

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
        # 수정: 목적지 큐를 python 전용 내부 위임 큐로 강제 고정 ✨
        update_status_task.apply_async(
            args=[update_payload],
            queue='python.internal.status.queue'
        )

    try:
        # ---------------------------------------------------------
        # 1. 데이터 검증 (Java Root Payload 대응)
        # ---------------------------------------------------------
        try:
            root_payload = VideoJobPayload(**data)
            request_dto = root_payload.encodingRequest
            task_id = request_dto.videoId
            logger.info(f"🎬 [시작] 영상 생성 작업 개시 - 영상ID: {task_id}")
        except ValidationError as ve:
            logger.error(f"❌ [데이터 규격 오류] 영상ID: {task_id} | 원인: {ve}")
            return "INVALID_PAYLOAD"

        # ---------------------------------------------------------
        # 2. 인프라 준비 및 초기 알림
        # ---------------------------------------------------------
        dispatch_status(JobStatus.PROCESSING.value, "작업 디렉토리 생성 및 리소스 확보 중", 5)
        
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir)
        composer = Composer(asset_mgr.work_dir)
        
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
            expected_clip_name = f"scene_{scene.order}.mp4" 
            potential_path = os.path.join(asset_mgr.work_dir, expected_clip_name)
            
            if os.path.exists(potential_path):
                logger.info(f"⏭️ [건너뛰기] 기존 생성된 클립 사용: {expected_clip_name}")
                clip_paths.append(potential_path)
                continue

            # 에셋 다운로드 및 렌더링
            img_path = asset_mgr.download_image(scene.image.url, idx)
            voice_path = asset_mgr.download_voice(scene.voice.url, idx) if scene.voice and scene.voice.url else None
            
            # VideoEngine: FFmpeg의 align 옵션이 제거된 안정화 버전 호출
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
        uploader = StorageService()
        public_url = uploader.upload(final_output_path, object_name=f"jobs/{task_id}/result.mp4")

        # ---------------------------------------------------------
        # 7. 성공 결과 보고
        # ---------------------------------------------------------
        duration = time.perf_counter() - start_time
        logger.info(f"✅ [성공] 영상 생성 완료 - 영상ID: {task_id} (소요시간: {duration:.2f}초)")
        
        dispatch_status(JobStatus.COMPLETED.value, "영상 생성 완료", 100, video_url=public_url)
        return "SUCCESS"

    except SoftTimeLimitExceeded:
        # t3.small 환경에서 타임아웃 발생 시 안전 종료 기회 확보
        error_msg = "인코딩 허용 시간 초과 (Soft Timeout)"
        logger.error(f"⚠️ [타임아웃] 영상ID: {task_id}")
        dispatch_status(JobStatus.FAILED.value, error_msg, error_msg=error_msg)
        raise 

    except Exception as e:
        logger.error(f"❌ [작업 실패] 영상ID: {task_id} | 재시도: {self.request.retries}/{self.max_retries} | 사유: {str(e)}", exc_info=True)
        
        # 마지막 시도까지 실패했을 경우에만 최종 실패 보고
        if self.request.retries >= self.max_retries:
            dispatch_status(JobStatus.FAILED.value, "최종 작업 실패", error_msg=str(e))
        
        # 네트워크/리소스 등 일시적 오류 가능성을 전제로 재시도 수행
        raise self.retry(exc=e)

    finally:
        # ---------------------------------------------------------
        # 8. 자원 해제 (Cleanup)
        # ---------------------------------------------------------
        if asset_mgr:
            asset_mgr.cleanup()
            logger.info(f"🧹 [정리] 임시 디렉토리 삭제 완료. 영상ID: {task_id}")
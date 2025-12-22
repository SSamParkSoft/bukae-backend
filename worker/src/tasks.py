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

# 로거 설정
logger = logging.getLogger(__name__)

@app.task(
    name='tasks.process_video', 
    bind=True, 
    max_retries=3, 
    default_retry_delay=30, # 일시적 네트워크 장애 대비 30초 대기 후 재시도
    acks_late=True,         # 작업 완료 후 ACK 전송 (처리 중 워커 다운 시 메시지 유실 방지)
    prefetch_multiplier=1   # 영상 처리는 고부하 작업이므로 한 번에 하나의 작업만 점유
)
def process_video(self, data: dict):
    """
    [영상 생성 메인 파이프라인 태스크]
    1. 파라미터 검증 (DTO)
    2. 에셋 다운로드 (이미지, 음성 등)
    3. 개별 씬 렌더링 (VideoEngine)
    4. 최종 합성 및 믹싱 (Composer)
    5. 결과물 업로드 (StorageService)
    """
    start_time = time.perf_counter()
    task_id = "UNKNOWN"
    notifier = Notifier()
    asset_mgr = None

    try:
        # ---------------------------------------------------------
        # 1. 데이터 검증 (Schema Validation)
        # ---------------------------------------------------------
        try:
            request_dto = EncodingRequest(**data)
            task_id = request_dto.videoId
            logger.info(f"🎬 [Start] 영상 생성 작업 개시 - JobID: {task_id}")
        except ValidationError as ve:
            logger.error(f"❌ [Task] 파라미터 검증 오류 (Schema Mismatch): {ve}")
            return "INVALID_PAYLOAD"

        # ---------------------------------------------------------
        # 2. 인프라 및 환경 준비
        # ---------------------------------------------------------
        # [수정] JobStatus.STARTING 제거 -> 바로 PROCESSING 단계로 진입
        notifier.send_status(task_id, JobStatus.PROCESSING.value, {"msg": "워커 리소스 할당 및 환경 준비 중"})
        
        # 작업 디렉토리 생성 및 관리 (AssetManager 내부에서 로컬 경로 관리)
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir)
        composer = Composer(asset_mgr.work_dir)
        
        # ---------------------------------------------------------
        # 3. 전역 리소스 처리 (예: 배경음악)
        # ---------------------------------------------------------
        bgm_path = None
        if request_dto.audio.bgm.enabled and request_dto.audio.bgm.url:
            notifier.progress(task_id, 5, "배경음악 에셋 다운로드 중...")
            bgm_path = asset_mgr.download_audio(request_dto.audio.bgm.url)

        # ---------------------------------------------------------
        # 4. 개별 씬 렌더링 파이프라인 (Loop)
        # ---------------------------------------------------------
        clip_paths = []
        scenes = request_dto.scenes
        total_scenes = len(scenes)

        for idx, scene in enumerate(scenes):
            # 진행률 계산 (10% ~ 80% 구간 할당하여 시각적 피드백 제공)
            progress = 10 + int((idx / total_scenes) * 70)
            notifier.progress(task_id, progress, f"장면 생성 중 ({idx + 1}/{total_scenes})")
            
            # [에셋 준비] 이미지 및 음성(TTS) 다운로드
            img_path = asset_mgr.download_image(scene.image.url, idx)
            voice_path = None
            if scene.voice and scene.voice.enabled and scene.voice.url:
                voice_path = asset_mgr.download_voice(scene.voice.url, idx)
            
            # [씬 렌더링] 개별 이미지/음성을 하나의 비디오 클립으로 변환 (FFmpeg 활용)
            # scene 객체 내부의 duration 등 상태값이 렌더링 결과에 따라 업데이트될 수 있음
            clip_path = video_engine.render_scene(scene, img_path, voice_path)
            clip_paths.append(clip_path)

        # ---------------------------------------------------------
        # 5. 최종 합성 (Composition & Audio Mixing)
        # ---------------------------------------------------------
        notifier.progress(task_id, 85, "최종 영상 합성 및 오디오 믹싱 진행 중...")
        # 생성된 클립들을 이어 붙이고 배경음악을 믹싱
        final_output_path = composer.concat_with_transitions(clip_paths, scenes, bgm_path)

        # ---------------------------------------------------------
        # 6. 결과물 클라우드 저장소 업로드 (Supabase/S3)
        # ---------------------------------------------------------
        notifier.progress(task_id, 95, "최종 결과물 서버 업로드 중...")
        uploader = StorageService()
        # Java 백엔드와의 규약을 위해 고정된 경로 구조 사용
        public_url = uploader.upload(final_output_path, object_name=f"jobs/{task_id}/result.mp4")

        # ---------------------------------------------------------
        # 7. 성공 알림 및 메트릭 기록
        # ---------------------------------------------------------
        end_time = time.perf_counter()
        duration = end_time - start_time
        logger.info(f"✅ [Success] 모든 프로세스 완료 - JobID: {task_id} (총 소요시간: {duration:.2f}s)")
        
        # [수정] JobStatus.COMPLETED -> JobStatus.COMPLETED.value 로 매칭
        # Java 백엔드(Spring Boot)의 DTO 규격에 맞춰 결과를 전송
        notifier.send_status(task_id, JobStatus.COMPLETED.value, {
            "videoUrl": public_url,
            "renderTimeSec": round(duration, 2),
            "completedAt": time.strftime('%Y-%m-%d %H:%M:%S')
        })
        return "SUCCESS"

    except Exception as e:
        # ---------------------------------------------------------
        # 8. 예외 처리 및 재시도(Retry) 전략
        # ---------------------------------------------------------
        logger.error(
            f"❌ [Task Error] JobID: {task_id} | Retry: {self.request.retries}/{self.max_retries} | Error: {str(e)}",
            exc_info=True # Stack Trace를 로그에 포함하여 디버깅 용이성 확보
        )

        # 재시도 횟수가 남아있고, 일시적 장애가 의심되는 경우 (예: 다운로드 타임아웃 등)
        if self.request.retries < self.max_retries:
            notifier.progress(task_id, -1, f"일시적 장애로 인해 재시도 중... ({self.request.retries + 1}회)")
            raise self.retry(exc=e)

        # 최종 실패 시 Java 백엔드에 FAILED 상태 알림 전송
        if task_id != "UNKNOWN":
            notifier.send_status(task_id, JobStatus.FAILED.value, {
                "error": str(e),
                "phase": "RUNTIME_ERROR",
                "failedAt": time.strftime('%Y-%m-%d %H:%M:%S')
            })
        raise e

    finally:
        # ---------------------------------------------------------
        # 9. 자원 해제 (Cleanup) - 가장 중요
        # ---------------------------------------------------------
        # 로컬 디스크 용량 관리를 위해 작업 완료/실패 여부와 관계없이 임시 파일 삭제
        if asset_mgr:
            asset_mgr.cleanup()
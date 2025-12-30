import logging
import time
import os
from celery.exceptions import SoftTimeLimitExceeded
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
    default_retry_delay=60, # 영상 처리는 복구에 시간이 걸리므로 재시도 간격을 1분으로 상향
    acks_late=True,         # 작업 완료 직전에 ACK를 보내 중단 시 유실 방지
    prefetch_multiplier=1   # 한 워커가 한 영상만 전담하여 메모리 폭사 방지
)
def process_video(self, data: dict):
    """
    [영상 생성 메인 파이프라인 태스크]
    
    리팩토링 의도:
    1. 멱등성(Idempotency): 재시도 시 이미 생성된 개별 씬(Scene) 클립은 건너뛰어 CPU 낭비를 막음.
    2. 자원 보호: SoftTimeLimitExceeded 발생 시 FFmpeg 프로세스를 정리할 시간을 확보함.
    3. 운영 가시성: 작업 단계별 로그를 상세히 남겨 장애 지점을 즉시 파악 가능하게 함.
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
            # Java에서 넘어온 데이터를 Pydantic DTO로 매핑
            request_dto = EncodingRequest(**data)
            task_id = request_dto.videoId
            logger.info(f"🎬 [시작] 영상 생성 작업 개시 - 영상ID: {task_id}")
        except ValidationError as ve:
            # 스키마 오류는 재시도해도 실패하므로 즉시 종료 (Fatal Error)
            logger.error(f"❌ [검증오류] 데이터 규격이 맞지 않습니다. 영상ID: {task_id} | 에러: {ve}")
            return "INVALID_PAYLOAD"

        # ---------------------------------------------------------
        # 2. 인프라 및 환경 준비
        # ---------------------------------------------------------
        notifier.send_status(task_id, JobStatus.PROCESSING.value, {"msg": "서버 리소스 점유 및 작업 디렉토리 생성 중"})
        
        # 작업 디렉토리 관리 객체 초기화
        asset_mgr = AssetManager(task_id)
        video_engine = VideoEngine(asset_mgr.work_dir)
        composer = Composer(asset_mgr.work_dir)
        
        # ---------------------------------------------------------
        # 3. 전역 리소스 다운로드 (배경음악 등)
        # ---------------------------------------------------------
        bgm_path = None
        if request_dto.audio.bgm.enabled and request_dto.audio.bgm.url:
            notifier.progress(task_id, 5, "배경음악 에셋 다운로드 중...")
            bgm_path = asset_mgr.download_audio(request_dto.audio.bgm.url)

        # ---------------------------------------------------------
        # 4. 개별 씬 렌더링 파이프라인 (루프 최적화)
        # ---------------------------------------------------------
        clip_paths = []
        scenes = request_dto.scenes
        total_scenes = len(scenes)

        for idx, scene in enumerate(scenes):
            # 10% ~ 85% 구간을 씬 렌더링에 할당
            current_progress = 10 + int((idx / total_scenes) * 75)
            notifier.progress(task_id, current_progress, f"장면 생성 중 ({idx + 1}/{total_scenes})")
            
            # [리팩토링: 재시도 최적화]
            # 워커 재시작 등으로 다시 실행된 경우, 로컬에 이미 생성된 클립 파일이 있는지 확인
            expected_clip_name = f"scene_{scene.sceneId}.mp4" # VideoEngine 내부 명명 규칙과 매칭 필요
            potential_path = os.path.join(asset_mgr.work_dir, expected_clip_name)
            
            if os.path.exists(potential_path):
                logger.info(f"⏭️ [건너뛰기] 이미 생성된 씬 클립을 발견했습니다. (Scene: {scene.sceneId})")
                clip_paths.append(potential_path)
                continue

            # 에셋 다운로드 (이미지, TTS 등)
            img_path = asset_mgr.download_image(scene.image.url, idx)
            voice_path = None
            if scene.voice and scene.voice.enabled and scene.voice.url:
                voice_path = asset_mgr.download_voice(scene.voice.url, idx)
            
            # 개별 씬 렌더링 (FFmpeg 실행)
            clip_path = video_engine.render_scene(scene, img_path, voice_path)
            clip_paths.append(clip_path)

        # ---------------------------------------------------------
        # 5. 최종 합성 (Composition & Audio Mixing)
        # ---------------------------------------------------------
        notifier.progress(task_id, 85, "최종 영상 합성 및 오디오 믹싱 중...")
        # 씬들을 이어 붙이고 BGM을 입히는 무거운 연산 수행
        final_output_path = composer.concat_with_transitions(clip_paths, scenes, bgm_path)

        # ---------------------------------------------------------
        # 6. 결과물 클라우드 업로드
        # ---------------------------------------------------------
        notifier.progress(task_id, 95, "최종 결과물 서버 업로드 중...")
        uploader = StorageService()
        public_url = uploader.upload(final_output_path, object_name=f"jobs/{task_id}/result.mp4")

        # ---------------------------------------------------------
        # 7. 완료 처리 및 메트릭 기록
        # ---------------------------------------------------------
        duration = time.perf_counter() - start_time
        logger.info(f"✅ [성공] 영상 생성 완료 - 영상ID: {task_id} (소요시간: {duration:.2f}초)")
        
        notifier.send_status(task_id, JobStatus.COMPLETED.value, {
            "videoUrl": public_url,
            "renderTimeSec": round(duration, 2),
            "completedAt": time.strftime('%Y-%m-%d %H:%M:%S')
        })
        return "SUCCESS"

    except SoftTimeLimitExceeded:
        # [운영 필수] Celery 설정의 soft_time_limit 도달 시 발생
        # 하드 킬(SIGKILL) 전에 수행 중인 FFmpeg를 중단하고 상태를 남길 기회를 가짐
        error_msg = "작업 허용 시간을 초과했습니다 (Soft Timeout)."
        logger.error(f"⚠️ [타임아웃] 영상ID: {task_id} | {error_msg}")
        if task_id != "UNKNOWN":
            notifier.send_status(task_id, JobStatus.FAILED.value, {"error": error_msg})
        raise 

    except Exception as e:
        # [장애 대응] 예외 발생 시 재시도 전략 및 로그 기록
        logger.error(f"❌ [작업오류] 영상ID: {task_id} | 시도횟수: {self.request.retries}/{self.max_retries} | 원인: {str(e)}", exc_info=True)

        # 네트워크 타임아웃 등 일시적인 문제는 재시도 수행
        if self.request.retries < self.max_retries:
            notifier.progress(task_id, -1, f"일시적 장애로 인해 재시도 중입니다... ({self.request.retries + 1}회)")
            raise self.retry(exc=e)

        # 최대 재시도 횟수 초과 시 최종 실패 알림
        if task_id != "UNKNOWN":
            notifier.send_status(task_id, JobStatus.FAILED.value, {
                "error": str(e),
                "phase": "FINAL_RUNTIME_ERROR"
            })
        raise e

    finally:
        # ---------------------------------------------------------
        # 8. 자원 해제 (Cleanup)
        # ---------------------------------------------------------
        # 작업 성공/실패 여부와 관계없이 로컬 디스크의 대용량 임시 파일은 반드시 삭제
        if asset_mgr:
            asset_mgr.cleanup()
            logger.info(f"🧹 [정리완료] 임시 디렉토리 삭제됨. 영상ID: {task_id}")
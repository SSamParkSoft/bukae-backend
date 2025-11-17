import os
import logging
import tempfile
import shutil
import requests
from app.api_client import ApiClient
from app.services.stt import transcribe_with_timeout
from app.services.llm.generation import generate_pre_editing_plan, generate_editing_plan
from .auto_edit_renderer import render_video_from_plan

logger = logging.getLogger(__name__)
api_client = ApiClient()

def run_editing_pipeline(job_id: str, source_video_url: str, product_info: dict):
    """
    사용자 업로드 영상 편집 파이프라인을 담당하는 서비스 함수입니다.
    """
    logger.info(f"Starting video editing pipeline for job_id: {job_id}")
    temp_dir = tempfile.mkdtemp()
    raw_video_path = os.path.join(temp_dir, f"{job_id}_raw.mp4")
    final_video_path = os.path.join(temp_dir, f"{job_id}_final.mp4")

    try:
        # 1. Update status: Start editing & download video
        api_client.update_studio_job_status(job_id, "PROCESSING", "원본 비디오를 다운로드 중입니다...")
        logger.info(f"🎞️ 비디오 다운로드 시작: {source_video_url}")
        r = requests.get(source_video_url, stream=True)
        with open(raw_video_path, "wb") as f:
            shutil.copyfileobj(r.raw, f)
        logger.info(f"비디오 다운로드 완료: {raw_video_path}")

        # 2. Update status: STT
        api_client.update_studio_job_status(job_id, "PROCESSING", "음성을 텍스트로 변환 중입니다...")
        transcript = transcribe_with_timeout(raw_video_path)
        if not transcript:
            raise ValueError("STT에 실패했거나 영상에 음성이 없습니다.")
        logger.info("STT 완료.")

        # 3. Generate editing plan
        pre_editing_plan = generate_pre_editing_plan(transcript, product_info)
        editing_plan = generate_editing_plan(
            whisper_transcript=transcript,
            product_info=product_info,
            video_context=pre_editing_plan.get("video_context_ideas", []),
            editing_rules=pre_editing_plan.get("editing_rules", [])
        )
        
        # 4. Render video using the new renderer
        api_client.update_studio_job_status(job_id, "PROCESSING", "영상 렌더링을 진행 중입니다...")
        render_video_from_plan(
            editing_plan=editing_plan,
            original_video_path=raw_video_path,
            output_path=final_video_path
        )

        # 5. Upload to storage
        api_client.update_studio_job_status(job_id, "PROCESSING", "완성된 영상을 업로드 중입니다...")
        final_video_url = upload_to_firebase(final_video_path, f"videos/{job_id}_final.mp4")

        # 6. Final status update: COMPLETED
        api_client.update_studio_job_status(
            job_id,
            "COMPLETED",
            "영상이 성공적으로 완성되었습니다!",
            result_video_url=final_video_url
        )
        logger.info(f"🎉 작업 완료: jobId={job_id}")

    except Exception as e:
        logger.error(f"❌ 비디오 처리 중 오류 발생: {e}", exc_info=True)
        api_client.update_studio_job_status(job_id, "FAILED", str(e))
        raise

    finally:
        logger.info("🧹 임시 파일을 정리합니다...")
        try:
            shutil.rmtree(temp_dir)
        except Exception as e:
            logger.warning(f"임시 파일 삭제에 실패했습니다: {e}")

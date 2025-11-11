import os
import logging
import tempfile
import shutil
import requests
from celery import shared_task

from ..storage_service import upload_to_firebase
from ..rendering_service import render_video
from ..api_client import update_edit_progress
from ..stt_service import transcribe_with_timeout
from ..crawling_service import crawl_product_info
from ..llm_service import generate_pre_editing_plan, generate_editing_plan

logger = logging.getLogger(__name__)

@shared_task(bind=True, name="app.tasks.process_edit_job")
def process_edit_job(self, edit_id: str, video_url: str, product_url: str):
    """
    AI 영상 편집의 전체 파이프라인을 수행하는 Celery 작업입니다.
    다운로드 -> STT -> 크롤링 -> LLM 편집 계획 -> 렌더링 -> 업로드
    """
    temp_dir = tempfile.mkdtemp()
    raw_video_path = os.path.join(temp_dir, f"{edit_id}_raw.mp4")
    final_video_path = os.path.join(temp_dir, f"{edit_id}_final.mp4")

    try:
        # 1. 상태 업데이트: 편집 시작 & 비디오 다운로드
        update_edit_progress(edit_id, status="EDITING", progress_detail="Downloading original video...")
        logger.info(f"🎞️ 비디오 다운로드 시작: {video_url}")
        r = requests.get(video_url, stream=True)
        with open(raw_video_path, "wb") as f:
            shutil.copyfileobj(r.raw, f)
        logger.info(f"비디오 다운로드 완료: {raw_video_path}")

        # 2. 상태 업데이트: STT 진행
        update_edit_progress(edit_id, status="EDITING", progress_detail="Performing Speech-to-Text...")
        logger.info("🎤 STT 시작...")
        transcript = transcribe_with_timeout(raw_video_path)
        if not transcript:
            raise ValueError("STT에 실패했거나 영상에 음성이 없습니다.")
        logger.info("STT 완료.")

        # 3. 상태 업데이트: 상품 정보 크롤링
        update_edit_progress(edit_id, status="EDITING", progress_detail="Crawling product information...")
        logger.info(f"🛍️ 상품 정보 크롤링 시작: {product_url}")
        product_info = crawl_product_info(product_url)
        if product_info.get("error"):
            raise ValueError(f"상품 정보 크롤링 실패: {product_info.get('error')}")
        logger.info("상품 정보 크롤링 완료.")

        # 4. 상태 업데이트: 1차 편집 계획 생성
        update_edit_progress(edit_id, status="EDITING", progress_detail="Generating initial editing ideas with LLM...")
        logger.info("🤖 1차 편집 계획 생성 시작 (LLM)...")
        pre_editing_plan = generate_pre_editing_plan(transcript, product_info)
        logger.info("1차 편집 계획 생성 완료.")

        # 5. 상태 업데이트: 최종 편집 계획 생성
        update_edit_progress(edit_id, status="EDITING", progress_detail="Generating final editing plan with LLM...")
        logger.info("🤖 최종 편집 계획 생성 시작 (LLM)...")
        editing_plan = generate_editing_plan(
            whisper_transcript=transcript,
            product_info=product_info,
            video_context=pre_editing_plan.get("video_context_ideas", []),
            editing_rules=pre_editing_plan.get("editing_rules", [])
        )
        logger.info("최종 편집 계획 생성 완료.")

        # 6. 상태 업데이트: 비디오 렌더링
        update_edit_progress(edit_id, status="EDITING", progress_detail="Rendering final video...")
        logger.info("🎬 비디오 렌더링 시작...")
        render_video(
            editing_plan=editing_plan,
            original_video_path=raw_video_path,
            output_path=final_video_path
        )
        logger.info(f"비디오 렌더링 완료: {final_video_path}")

        # 7. 상태 업데이트: Firebase 업로드
        update_edit_progress(edit_id, status="EDITING", progress_detail="Uploading final video...")
        logger.info("☁️ 최종 비디오 업로드 시작...")
        destination_blob = f"videos/{edit_id}_final.mp4"
        final_video_url = upload_to_firebase(final_video_path, destination_blob)
        logger.info(f"✅ 최종 업로드된 비디오 URL: {final_video_url}")

        # 8. 최종 상태 업데이트: 완료
        update_edit_progress(
            edit_id,
            status="COMPLETED",
            progress_detail="Editing completed successfully.",
            final_url=final_video_url
        )
        logger.info(f"🎉 작업 완료: editId={edit_id}")

        return {"status": "SUCCESS", "final_video_url": final_video_url}

    except Exception as e:
        logger.error(f"❌ 비디오 처리 중 오류 발생: {e}", exc_info=True)
        # 에러 발생 시 상태 업데이트
        update_edit_progress(
            edit_id,
            status="FAILED",
            progress_detail=str(e)
        )
        raise

    finally:
        # 임시 파일 정리
        logger.info("🧹 임시 파일 정리 중...")
        try:
            shutil.rmtree(temp_dir)
        except Exception as e:
            logger.warning(f"임시 파일 삭제 실패: {e}")

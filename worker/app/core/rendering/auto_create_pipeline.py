import logging
import os
import shutil
import tempfile

from app.services.llm.generation import generate_script
from app.services.tts import generate_audio_from_text
from app.services.storage import upload_to_firebase
from .auto_create_renderer import create_slideshow_from_images_and_audio

logger = logging.getLogger(__name__)
api_client = ApiClient()

def run_generation_pipeline(generation_id: str, product_info: dict, image_urls: list):
    """
    영상 생성의 전체 파이프라인을 담당하는 서비스 함수입니다.
    Celery Task로부터 호출되어 실제 비즈니스 로직을 수행합니다.
    """
    logger.info(f"Starting video generation pipeline for generation_id: {generation_id}")
    temp_dir = tempfile.mkdtemp()
    audio_file_path = os.path.join(temp_dir, f"{generation_id}.mp3")
    final_video_path = os.path.join(temp_dir, f"{generation_id}.mp4")
    
    try:
        # 1. Update status to PROCESSING
        api_client.update_studio_job_status(generation_id, "PROCESSING", "상품 정보를 분석 중입니다...")
        
        # 2. Generate script using LLM
        generated_script = generate_script(product_info)
        if not generated_script:
            raise ValueError("Failed to generate script.")

        # 3. Generate audio from script (TTS)
        api_client.update_studio_job_status(generation_id, "PROCESSING", "영상 음성을 생성 중입니다...")
        generate_audio_from_text(generated_script, audio_file_path)

        # 4. Render video using the new renderer
        api_client.update_studio_job_status(generation_id, "PROCESSING", "슬라이드쇼 영상을 제작 중입니다...")
        create_slideshow_from_images_and_audio(
            image_urls=image_urls,
            audio_path=audio_file_path,
            output_path=final_video_path
        )

        # 6. Upload final video to storage
        api_client.update_studio_job_status(generation_id, "PROCESSING", "완성된 영상을 업로드 중입니다...")
        result_video_url = upload_to_firebase(final_video_path, f"generated_videos/{generation_id}.mp4")

        # 7. Update status to COMPLETED with result URL
        api_client.update_studio_job_status(generation_id, "COMPLETED", result_video_url=result_video_url)
        logger.info(f"Video generation completed successfully for generation_id: {generation_id}")

    except Exception as e:
        logger.error(f"Video generation pipeline failed for generation_id: {generation_id}. Error: {e}", exc_info=True)
        api_client.update_studio_job_status(generation_id, "FAILED", str(e))
        raise
    finally:
        if os.path.exists(temp_dir):
            shutil.rmtree(temp_dir)

import logging
import os
from app.celery import celery_app
from app.core.llm.generation import generate_script as llm_generate_script
from app.clients.tts_client import generate_audio_from_text as tts_generate_audio
from app.core.rendering.video_constants import DEFAULT_TTS_SPEED
from .base_task import PipelineTask

logger = logging.getLogger(__name__)

# --- Auto Create 파이프라인용 AI 태스크 ---

@celery_app.task(name="ai.generate_script", base=PipelineTask)
def generate_script(data: dict) -> dict:
    """LLM을 사용하여 상품 정보로부터 스크립트를 생성합니다."""
    logger.info(f"태스크 시작: generate_script 데이터 수신: {data}")
    product_info = data.get("product_info")
    logger.info(f"AI 태스크: Job {data.get('job_id')}에 대한 스크립트 생성 중")
    
    script = llm_generate_script(product_info)
    if not script:
        raise ValueError("Failed to generate script.")
        
    data["script"] = script
    data["status_update"] = "영상 음성을 생성 중입니다..."
    return data

@celery_app.task(name="ai.generate_audios", base=PipelineTask)
def generate_audios(data: dict) -> dict:
    """제공된 스크립트 각각에 대해 개별 TTS 음성 파일을 생성합니다."""
    logger.info(f"태스크 시작: generate_audios 데이터 수신: {data}")
    
    image_script_pairs = data.get("imageScriptPairs")
    if not image_script_pairs:
        raise ValueError("No image-script pairs provided to generate audio.")

    temp_dir = data.get("temp_dir")
    audio_paths = []
    
    for i, pair in enumerate(image_script_pairs):
        script = pair['script']
        audio_path = os.path.join(temp_dir, f"audio_{i}.mp3")
        logger.info(f"AI 태스크: Job {data.get('job_id')}의 {i+1}/{len(image_script_pairs)}번째 스크립트에 대한 음성 생성 중")
        tts_generate_audio(script, audio_path, speed=DEFAULT_TTS_SPEED)
        audio_paths.append(audio_path)

    data["audio_paths"] = audio_paths
    data["status_update"] = "슬라이드쇼 영상을 제작 중입니다..."
    return data

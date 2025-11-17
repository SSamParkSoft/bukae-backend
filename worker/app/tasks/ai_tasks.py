import logging
from app.celery import celery_app
from app.core.llm.generation import generate_script as llm_generate_script, generate_pre_editing_plan as llm_generate_pre_editing_plan, generate_editing_plan as llm_generate_editing_plan
from app.clients.tts_client import generate_audio_from_text as tts_generate_audio
from app.clients.stt_client import transcribe_with_timeout as stt_transcribe
from .base_task import PipelineTask

logger = logging.getLogger(__name__)

# --- Auto Create 파이프라인용 AI 태스크 ---

@celery_app.task(name="ai.generate_script", base=PipelineTask)
def generate_script(data: dict) -> dict:
    """LLM을 사용하여 상품 정보로부터 스크립트를 생성합니다."""
    logger.info(f"TASK START: generate_script received data: {data}")
    product_info = data.get("product_info")
    logger.info(f"AI-TASK: Generating script for job {data.get('job_id')}")
    
    script = llm_generate_script(product_info)
    if not script:
        raise ValueError("Failed to generate script.")
        
    data["script"] = script
    data["status_update"] = "영상 음성을 생성 중입니다..."
    return data

@celery_app.task(name="ai.generate_audio", base=PipelineTask)
def generate_audio(data: dict) -> dict:
    """생성된 스크립트로부터 TTS를 사용하여 음성 파일을 생성합니다."""
    logger.info(f"TASK START: generate_audio received data: {data}")
    script = data.get("script")
    audio_path = data.get("audio_path")
    logger.info(f"AI-TASK: Generating audio for job {data.get('job_id')}")
    
    # 이제 프롬프트에서 깨끗한 텍스트를 생성하므로, 원본 스크립트를 그대로 사용합니다.
    # 속도만 1.5배속으로 지정합니다.
    tts_generate_audio(script, audio_path, speed=1.5)
    
    data["status_update"] = "슬라이드쇼 영상을 제작 중입니다..."
    return data

# --- Auto Edit 파이프라인용 AI 태스크 ---

@celery_app.task(name="ai.transcribe_audio", base=PipelineTask)
def transcribe_audio(data: dict) -> dict:
    """영상 파일에서 음성을 추출하여 텍스트로 변환합니다 (STT)."""
    logger.info(f"TASK START: transcribe_audio received data: {data}")
    raw_video_path = data.get("raw_video_path")
    logger.info(f"AI-TASK: Transcribing audio for job {data.get('job_id')}")
    
    transcript = stt_transcribe(raw_video_path)
    if not transcript:
        raise ValueError("STT failed or no audio in video.")
        
    data["transcript"] = transcript
    data["status_update"] = "영상 편집 계획을 생성 중입니다..."
    return data

@celery_app.task(name="ai.generate_editing_plan", base=PipelineTask)
def generate_editing_plan(data: dict) -> dict:
    """STT 결과와 상품 정보를 바탕으로 LLM을 사용하여 편집 계획을 생성합니다."""
    logger.info(f"TASK START: generate_editing_plan received data: {data}")
    transcript = data.get("transcript")
    product_info = data.get("product_info")
    logger.info(f"AI-TASK: Generating editing plan for job {data.get('job_id')}")
    
    pre_editing_plan = llm_generate_pre_editing_plan(transcript, product_info)
    editing_plan = llm_generate_editing_plan(
        whisper_transcript=transcript,
        product_info=product_info,
        video_context=pre_editing_plan.get("video_context_ideas", []),
        editing_rules=pre_editing_plan.get("editing_rules", [])
    )
    
    data["editing_plan"] = editing_plan
    data["status_update"] = "영상 렌더링을 진행 중입니다..."
    return data

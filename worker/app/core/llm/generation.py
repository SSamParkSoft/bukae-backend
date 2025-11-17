import json
import logging

from app.clients.gemini_client import model
from .prompts import EDITING_PLAN_PROMPT, PRE_EDITING_PLAN_PROMPT, SCRIPT_GENERATION_PROMPT
from .parsers import parse_llm_json_response

logger = logging.getLogger(__name__)


def generate_editing_plan(whisper_transcript: dict, product_info: dict, video_context: dict, editing_rules: list) -> dict:
    """LLM을 사용하여 최종 영상 편집 계획을 JSON 형태로 생성합니다.

    음성 대본, 상품 정보, 사전 정의된 영상 맥락과 편집 규칙을 종합하여
    최종 편집 계획(컷, 자막, 오버레이 등)을 생성합니다.

    Args:
        whisper_transcript (dict): Whisper STT로 생성된 음성 대본 딕셔너리.
        product_info (dict): 크롤링된 상품 정보 딕셔너리.
        video_context (dict): 사전 편집 계획에서 생성된 영상의 시각적 맥락.
        editing_rules (list): 사전 편집 계획에서 생성된 편집 규칙 리스트.

    Returns:
        dict: LLM이 생성한 최종 편집 계획 딕셔너리.

    Raises:
        RuntimeError: Gemini 모델이 로드되지 않았을 경우 발생합니다.
        ValueError: LLM의 응답이 유효한 JSON이 아닐 경우 발생합니다.
    """
    if not model:
        raise RuntimeError("Gemini 모델이 로드되지 않았습니다.")

    prompt = EDITING_PLAN_PROMPT.format(
        whisper_transcript=json.dumps(whisper_transcript, indent=2, ensure_ascii=False),
        product_info=json.dumps(product_info, indent=2, ensure_ascii=False),
        video_context=json.dumps(video_context, indent=2, ensure_ascii=False),
        editing_rules=json.dumps(editing_rules, indent=2, ensure_ascii=False)
    )
    
    response = model.generate_content(contents=prompt)
    editing_plan = parse_llm_json_response(response)
    return editing_plan


def generate_pre_editing_plan(whisper_transcript: dict, product_info: dict) -> dict:
    """LLM을 사용하여 편집에 필요한 시각적 맥락과 규칙(사전 편집 계획)을 생성합니다.

    음성 대본과 상품 정보를 바탕으로, 후속 편집 계획 수립에 필요한
    '영상 시각적 맥락'과 '편집 규칙' 아이디어를 미리 생성합니다.

    Args:
        whisper_transcript (dict): Whisper STT로 생성된 음성 대본 딕셔너리.
        product_info (dict): 크롤링된 상품 정보 딕셔너리.

    Returns:
        dict: 'video_context_ideas'와 'editing_rules'를 포함하는 사전 편집 계획 딕셔너리.

    Raises:
        RuntimeError: Gemini 모델이 로드되지 않았을 경우 발생합니다.
        ValueError: LLM의 응답이 유효한 JSON이 아닐 경우 발생합니다.
    """
    if not model:
        raise RuntimeError("Gemini 모델이 로드되지 않았습니다.")

    prompt = PRE_EDITING_PLAN_PROMPT.format(
        whisper_transcript=json.dumps(whisper_transcript, indent=2, ensure_ascii=False),
        product_info=json.dumps(product_info, indent=2, ensure_ascii=False)
    )

    response = model.generate_content(contents=prompt)
    pre_editing_plan = parse_llm_json_response(response)
    logger.info(f"Generated pre-editing plan: {json.dumps(pre_editing_plan, indent=2, ensure_ascii=False)}")
    return pre_editing_plan


def generate_script(product_info: dict) -> str:
    """LLM을 사용하여 상품 정보 기반의 광고 영상 스크립트를 생성합니다.

    주어진 상품 정보를 바탕으로, 사용자가 직접 촬영할 수 있는 40초 분량의
    구체적인 영상 스크립트(대사, 행동 지시 등)를 텍스트로 생성합니다.

    Args:
        product_info (dict): 크롤링된 상품 정보 딕셔너리.

    Returns:
        str: LLM이 생성한 최종 영상 스크립트 텍스트.

    Raises:
        RuntimeError: Gemini 모델이 로드되지 않았을 경우 발생합니다.
    """
    if not model:
        raise RuntimeError("Gemini 모델이 로드되지 않았습니다.")
        
    prompt = SCRIPT_GENERATION_PROMPT.format(
        product_info=json.dumps(product_info, indent=2, ensure_ascii=False)
    )

    response = model.generate_content(contents=prompt)
    return response.text.strip()

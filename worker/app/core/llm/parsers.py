import json
import logging

logger = logging.getLogger(__name__)

def parse_llm_json_response(response) -> dict:
    """LLM의 텍스트 응답에서 JSON 객체를 파싱하여 반환합니다.

    LLM이 생성한 텍스트 응답에 포함될 수 있는 마크다운 JSON 코드 블록
    (e.g., ```json ... ```)을 자동으로 처리하고, 순수한 JSON 문자열을
    파이썬 딕셔너리로 변환합니다.

    Args:
        response: `google.generativeai` 모델의 `generate_content` 호출 결과.
                  `.text` 속성을 통해 텍스트 응답에 접근할 수 있어야 합니다.

    Returns:
        dict: 성공적으로 파싱된 JSON 데이터를 담은 딕셔너리.

    Raises:
        ValueError: 응답 텍스트가 유효한 JSON 형식이 아닐 경우 발생합니다.
    """
    try:
        response_text = response.text.strip()
        
        # 마크다운 JSON 코드 블록 제거
        if response_text.startswith("```json"):
            response_text = response_text[7:]
        if response_text.endswith("```"):
            response_text = response_text[:-3]
        
        return json.loads(response_text)
    except (json.JSONDecodeError, ValueError) as e:
        logger.error(f"LLM 응답 파싱 오류: {e}")
        logger.error(f"LLM 원본 응답: {response.text}")
        raise ValueError("LLM이 유효한 JSON을 반환하지 않았습니다.")
    except Exception as e:
        logger.error(f"예상치 못한 파싱 오류: {e}")
        logger.error(f"LLM 원본 응답: {response.text}")
        raise

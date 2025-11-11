import os
import google.generativeai as genai
from dotenv import load_dotenv
import json
import logging

logger = logging.getLogger("llm_service")

# .env 파일에서 환경 변수 로드
load_dotenv()

# 1️⃣ 개인 API 키 설정
# 환경 변수 GOOGLE_API_KEY를 사용합니다.
google_api_key = os.getenv("GOOGLE_API_KEY")
if not google_api_key:
    raise ValueError("GOOGLE_API_KEY 환경 변수가 설정되지 않았습니다.")
genai.configure(api_key=google_api_key)

# 2️⃣ 모델 선택
model_name = os.getenv("GEMINI_MODEL_NAME")
if not model_name:
    raise ValueError("GEMINI_MODEL_NAME 환경 변수가 설정되지 않았습니다.")
model = genai.GenerativeModel(model_name)

# LLM을 사용하여 영상 편집 계획을 JSON 형태로 생성합니다.
def generate_editing_plan(whisper_transcript: dict, product_info: dict, video_context: dict, editing_rules: list) -> dict:
    master_prompt = f"""
    당신은 AI 기반 숏폼 비디오 편집 전문가입니다.
    주어진 정보를 바탕으로 제휴 마케팅에 최적화된 고품질 숏폼 비디오 편집 계획을 JSON 형태로 생성해야 합니다.
    다음은 비디오 편집에 필요한 정보입니다:

    1. 음성 대본 (Whisper Transcript):
    {json.dumps(whisper_transcript, indent=2, ensure_ascii=False)}

    2. 상품 정보 (Product Information):
    {json.dumps(product_info, indent=2, ensure_ascii=False)}

    3. 영상 시각적 맥락 (Video Visual Context):
    {json.dumps(video_context, indent=2, ensure_ascii=False)}

    4. Bookae 편집 규칙 (Editing Rules):
    {json.dumps(editing_rules, indent=2, ensure_ascii=False)}

    ---
    **매우 중요한 편집 규칙:**
    - "subtitles" 필드에는 '음성 대본 (Whisper Transcript)'의 모든 텍스트 조각이 반드시 포함되어야 합니다. 어떤 텍스트도 생략해서는 안 됩니다.
    - 각 자막은 음성 대본의 시간(start, end)과 내용을 정확히 반영해야 합니다.
    ---
    편집 계획은 다음 JSON 스키마를 따라야 합니다:
    {{
      "clips": [
        {{ "type": "trim", "source": "original", "start": float, "end": float, "reason": "클립 선택 이유" }},
      ],
      "subtitles": [
        {{ "text": "자막 내용", "start": float, "end": float, "style": "basic" | "highlight", "reason": "자막 추가 이유" }},
      ],
      "overlays": [
        {{ "type": "image" | "text", "content": "이미지 URL 또는 텍스트", "start": float, "end": float, "position": "top-left" | "center", "reason": "오버레이 추가 이유" }},
      ],
      "audio": [
        {{ "type": "bgm", "url": "bgm.mp3", "volume": float, "start_offset": float, "reason": "BGM 추가 이유" }},
        {{ "type": "main_audio", "volume": float, "reason": "원본 오디오 볼륨 조절 이유" }}
      ]
    }}
    ---
    JSON 편집 계획:
    """

    response = model.generate_content(
        contents=master_prompt
    )

    try:
        response_text = response.text.strip()
        if response_text.startswith("```json"):
            response_text = response_text[7:]
        if response_text.endswith("```"):
            response_text = response_text[:-3]
        
        editing_plan = json.loads(response_text)
        return editing_plan
    except (json.JSONDecodeError, ValueError) as e:
        print(f"LLM 응답 파싱 오류: {e}")
        print(f"LLM 원본 응답: {response.text}")
        raise ValueError("LLM이 유효한 JSON을 반환하지 않았습니다.")

# LLM을 사용하여 편집에 필요한 시각적 맥락과 규칙을 생성합니다.
def generate_pre_editing_plan(whisper_transcript: dict, product_info: dict) -> dict:
    master_prompt = f"""
    당신은 영상 편집 전문가를 위한 AI 어시스턴트입니다.
    주어진 음성 대본과 상품 정보를 바탕으로, 영상 편집에 필요한
    '영상 시각적 맥락 (video_context_ideas)'과 '편집 규칙 (editing_rules)'을 JSON 형태로 생성해주세요.

    ---
    음성 대본 (Whisper Transcript):
    {json.dumps(whisper_transcript, indent=2, ensure_ascii=False)}

    상품 정보 (Product Information):
    {json.dumps(product_info, indent=2, ensure_ascii=False)}
    ---

    생성해야 할 JSON 스키마:
    {{
      "video_context_ideas": [
        "짧은 시간 (예: 0:05)대의 영상 내용 언급, (예: 0:05: 제품 클로즈업)",
        "상품 특징이 드러나는 영상 내용 언급"
      ],
      "editing_rules": [
        "항상 지켜야 할 편집 규칙 (예: 초반 3초에 훅(Hook) 추가)",
        "스크립트에 없는 추가적인 편집 지시 (예: 인트로에 강렬한 비트의 BGM 삽입)"
      ]
    }}

    - `video_context_ideas`: 음성 대본에서 상품 특징이 언급되는 특정 시간대나, 편집 시 활용할 만한 시각적 요소에 대한 아이디어를 요약해주세요. 시간 정보가 있다면 함께 명시해주세요.
    - `editing_rules`: 영상 전체에 적용되거나, 특정 구간에 필요한 독창적인 편집 아이디어를 규칙 형태로 제시해주세요.
    - 예시: 
        {{
            "video_context_ideas": ["0:10: 상품 패키지 보여주기", "0:25: 사용자가 제품을 직접 사용하는 모습"],
            "editing_rules": ["초반 3초 이내에 시청자의 시선을 끄는 강렬한 인트로를 포함", "상품의 핵심 기능을 강조하는 텍스트 오버레이 사용", "전환 효과는 부드럽게 처리", "배경음악은 경쾌하고 생동감 있는 분위기로 선정"]
        }}
    
    JSON 응답 외에 다른 설명은 포함하지 마십시오.
    """

    response = model.generate_content(
        contents=master_prompt
    )

    try:
        response_text = response.text.strip()
        if response_text.startswith("```json"):
            response_text = response_text[7:]
        if response_text.endswith("```"):
            response_text = response_text[:-3]
        
        pre_editing_plan = json.loads(response_text)
        logger.info(f"Generated pre-editing plan: {json.dumps(pre_editing_plan, indent=2, ensure_ascii=False)}")
        return pre_editing_plan
    except (json.JSONDecodeError, ValueError) as e:
        print(f"LLM 응답 파싱 오류: {e}")
        print(f"LLM 원본 응답: {response.text}")
        raise ValueError("LLM이 유효한 JSON을 반환하지 않았습니다.")

# LLM을 사용하여 상품 정보 기반의 영상 스크립트를 생성합니다.
def generate_script(product_info: dict) -> str:
    master_prompt = f"""
    당신은 숏폼 광고 영상 전문 카피라이터입니다.
    주어진 상품 정보를 바탕으로, 사용자가 직접 영상을 촬영할 수 있도록 구체적인 **40초 분량의 영상 스크립트**를 작성해야 합니다.

    상품 정보:
    {json.dumps(product_info, indent=2, ensure_ascii=False)}

    스크립트 작성 가이드라인:
    1.  **총 길이**: 반드시 40초 내외로 구성되어야 합니다.
    2.  **구조**: [오프닝 (3초)] - [문제 제기/관심 유도 (10초)] - [상품 소개 및 해결책 제시 (20초)] - [클로징/행동 유도 (7초)] 구조를 따르세요.
    3.  **지시문**: 괄호 `()` 안에 촬영에 필요한 행동 지시나 화면 구성을 구체적으로 명시해주세요. (예: (제품을 클로즈업하며), (밝은 표정으로))
    4.  **내레이션/대사**: 사용자가 그대로 읽을 수 있도록 자연스러운 구어체로 작성해주세요.
    ---
    영상 스크립트:
    """

    response = model.generate_content(
        contents=master_prompt
    )
    return response.text.strip()
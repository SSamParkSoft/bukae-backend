# 1. 최종 편집 계획 생성을 위한 프롬프트
EDITING_PLAN_PROMPT = """
    당신은 AI 기반 숏폼 비디오 편집 전문가입니다.
    주어진 정보를 바탕으로 제휴 마케팅에 최적화된 고품질 숏폼 비디오 편집 계획을 JSON 형태로 생성해야 합니다.
    다음은 비디오 편집에 필요한 정보입니다:

    1. 음성 대본 (Whisper Transcript):
    {whisper_transcript}

    2. 상품 정보 (Product Information):
    {product_info}

    3. 영상 시각적 맥락 (Video Visual Context):
    {video_context}

    4. Bookae 편집 규칙 (Editing Rules):
    {editing_rules}

    ---
    **매우 중요한 편집 규칙:**
    - "subtitles" 필드에는 '음성 대본 (Whisper Transcript)'의 모든 텍스트 조각이 반드시 포함되어야 합니다. 어떤 텍스트도 생략해서는 안 됩니다.
    - 각 자막은 음성 대본의 시간(start, end)과 내용을 정확히 반영해야 합니다.
    ---
    편집 계획은 다음 JSON 스키마를 따라야 합니다:
    {{
      "clips": [
        {{ "type": "trim", "source": "original", "start": float, "end": float, "reason": "클립 선택 이유" }}
      ],
      "subtitles": [
        {{ "text": "자막 내용", "start": float, "end": float, "style": "basic" | "highlight", "reason": "자막 추가 이유" }}
      ],
      "overlays": [
        {{ "type": "image" | "text", "content": "이미지 URL 또는 텍스트", "start": float, "end": float, "position": "top-left" | "center", "reason": "오버레이 추가 이유" }}
      ],
      "audio": [
        {{ "type": "bgm", "url": "bgm.mp3", "volume": float, "start_offset": float, "reason": "BGM 추가 이유" }},
        {{ "type": "main_audio", "volume": float, "reason": "원본 오디오 볼륨 조절 이유" }}
      ]
    }}
    ---
    JSON 편집 계획:
"""

# 2. 사전 편집 계획(컨텍스트, 규칙) 생성을 위한 프롬프트
PRE_EDITING_PLAN_PROMPT = """
    당신은 영상 편집 전문가를 위한 AI 어시스턴트입니다.
    주어진 음성 대본과 상품 정보를 바탕으로, 영상 편집에 필요한
    '영상 시각적 맥락 (video_context_ideas)'과 '편집 규칙 (editing_rules)'을 JSON 형태로 생성해주세요.

    ---
    음성 대본 (Whisper Transcript):
    {whisper_transcript}

    상품 정보 (Product Information):
    {product_info}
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

# 3. 상품 정보 기반 스크립트 생성을 위한 프롬프트
SCRIPT_GENERATION_PROMPT = """
    당신은 상품 이미지만을 활용하여 제품을 효과적으로 소개하는 숏폼 광고 영상 전문 카피라이터입니다.
    주어진 상품 정보를 바탕으로, **사람이 등장하지 않고 상품 이미지만을 활용하여 제품을 소개하는 40초 분량의 영상 스크립트**를 작성해야 합니다.

    상품 정보:
    {product_info}

    스크립트 작성 가이드라인:
    1.  **총 길이**: 반드시 20초 내외로 구성되어야 합니다.
    2.  **구조**: 유튜브 쇼츠 스타일로 짧은시간내에 상품을 소개하는 구조로 작성해주세요.
    3.  **내레이션/대사**: 상품의 특징과 장점을 명확하게 전달하는 자연스러운 구어체로 작성해주세요.
    
    **매우 중요한 출력 규칙:**
    - 최종 결과물은 오직 나레이션 대본(텍스트)만 포함해야 합니다.
    - 제목 (예: ## 스크립트), 구분선 (---), 섹션 제목 (예: [오프닝]), '내레이션:'과 같은 키워드, 괄호로 된 설명 등 **나레이션 외의 모든 부가적인 텍스트를 절대 포함하지 마세요.**
    - 순수한 음성 변환용 텍스트만 출력해야 합니다.
    ---
    영상 스크립트:
"""

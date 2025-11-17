import os
import google.generativeai as genai
from dotenv import load_dotenv
import logging

logger = logging.getLogger(__name__)

# .env 파일에서 환경 변수 로드
load_dotenv()

# API 키 및 모델 설정
google_api_key = os.getenv("GOOGLE_API_KEY")
if not google_api_key:
    # raise ValueError("GOOGLE_API_KEY 환경 변수가 설정되지 않았습니다.")
    logger.warning("GOOGLE_API_KEY 환경 변수가 설정되지 않았습니다. Gemini 클라이언트가 비활성화됩니다.")
    model = None
else:
    genai.configure(api_key=google_api_key)
    model_name = os.getenv("GEMINI_MODEL_NAME")
    if not model_name:
        raise ValueError("GEMINI_MODEL_NAME 환경 변수가 설정되지 않았습니다.")

    # 패키지 레벨에서 사용할 모델 객체 생성
    try:
        model = genai.GenerativeModel(model_name)
        logger.info(f"✅ Gemini 모델 '{model_name}'이 성공적으로 로드되었습니다.")
    except Exception as e:
        logger.error(f"❌ Gemini 모델 로드에 실패했습니다: {e}", exc_info=True)
        model = None

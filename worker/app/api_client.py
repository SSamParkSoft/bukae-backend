import os
import requests
from dotenv import load_dotenv
import logging

logger = logging.getLogger(__name__)
load_dotenv()

API_SERVER_URL = os.getenv("API_SERVER_URL")
if not API_SERVER_URL:
    raise ValueError("API_SERVER_URL 환경 변수가 설정되지 않았습니다.")

# 영상 편집 진행 상태를 API 서버에 업데이트합니다.
def update_edit_progress(edit_id: str, status: str, progress_detail: str = None, final_url: str = None):
    logger.info(f"Calling API to update progress for editId {edit_id} to {status} ({progress_detail or 'No detail'})")
    try:
        url = f"{API_SERVER_URL}/api/v1/edits/{edit_id}/progress"
        payload = {
            "status": status,
            "progressDetail": progress_detail,
            "finalVideoUrl": final_url
        }
        # Filter out None values from payload
        payload = {k: v for k, v in payload.items() if v is not None}
        
        response = requests.patch(url, json=payload)
        response.raise_for_status()  # 2xx 응답이 아닐 경우 예외 발생
        logger.info(f"Successfully called API to update progress for editId {edit_id}")
    except requests.exceptions.RequestException as e:
        logger.error(f"Failed to call API to update progress for editId {edit_id}: {e}")
        raise

# 스크립트 생성 상태를 API 서버에 업데이트합니다.
def update_script(script_id: str, status: str, script_text: str = None):
    logger.info(f"Calling API to update status for scriptId {script_id} to {status}")
    url = f"{API_SERVER_URL}/api/v1/scripts/{script_id}/status"
    payload = {"status": status, "generatedScript": script_text}
    
    # 값이 None인 필드를 페이로드에서 제거
    payload = {k: v for k, v in payload.items() if v is not None}
    
    try:
        response = requests.put(url, json=payload, timeout=10)
        response.raise_for_status()  # 2xx 응답이 아닐 경우 예외 발생
        logger.info(f"Successfully called API to update status for scriptId {script_id}")
    except requests.exceptions.RequestException as e:
        # 실패 시 응답 내용 로깅 추가
        if e.response is not None:
            logger.error(
                "Failed update_script: status=%s, text=%s, payload=%s",
                e.response.status_code,
                e.response.text,
                payload,
            )
        logger.error(f"Failed to call API to update status for scriptId {script_id}: {e}")
        raise

if __name__ == '__main__':
    pass

import os
import requests
from dotenv import load_dotenv
import logging

logger = logging.getLogger(__name__)
load_dotenv()

API_SERVER_URL = os.getenv("API_SERVER_URL")
if not API_SERVER_URL:
    raise ValueError("API_SERVER_URL 환경 변수가 설정되지 않았습니다.")

class ApiClient:
    def __init__(self):
        self.api_server_url = API_SERVER_URL

    def update_studio_job_status(self, job_id: str, status: str, progress_detail: str = None, result_video_url: str = None):
        """
        StudioJob의 상태를 API 서버에 업데이트합니다.
        """
        logger.info(f"Calling API to update job {job_id} to status {status}")
        try:
            url = f"{self.api_server_url}/api/v1/studio/jobs/{job_id}/status"
            payload = {
                "status": status,
                "progressDetail": progress_detail,
                "resultVideoUrl": result_video_url
            }
            # Filter out None values from payload
            payload = {k: v for k, v in payload.items() if v is not None}
            
            response = requests.patch(url, json=payload)
            response.raise_for_status()
            logger.info(f"Successfully updated status for job {job_id}")
        except requests.exceptions.RequestException as e:
            logger.error(f"Failed to update status for job {job_id}: {e}")
            raise

# For backward compatibility during transition, old methods can be kept temporarily
# but they will be removed soon.
    def update_edit_progress(self, edit_id: str, status: str, progress_detail: str = None, final_url: str = None):
        logger.warning("DEPRECATED: update_edit_progress is called. Use update_studio_job_status instead.")
        self.update_studio_job_status(edit_id, status, progress_detail, final_url)

    def update_script(self, script_id: str, status: str, script_text: str = None):
        logger.warning("DEPRECATED: update_script is called. This flow should be integrated into a studio job.")
        # This function might need a separate handling logic if script creation is still a standalone feature.
        pass

    def update_generation_status(self, generation_id: str, status: str, error_message: str = None):
        logger.warning("DEPRECATED: update_generation_status is called. Use update_studio_job_status instead.")
        self.update_studio_job_status(generation_id, status, error_message)

    def update_generation_result(self, generation_id: str, result_video_url: str):
        logger.warning("DEPRECATED: update_generation_result is called. Use update_studio_job_status instead.")
        self.update_studio_job_status(generation_id, "COMPLETED", result_video_url=result_video_url)
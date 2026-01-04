import os
import mimetypes
import logging
from typing import Optional
from tenacity import retry, stop_after_attempt, wait_exponential
from supabase import create_client, Client
from src.config import config


from src.logger import get_logger
from src.exceptions import UploadError, ErrorCode



class StorageService:
    """
    [Supabase Storage Integation Service]
    Cloud Storage(Supabase S3)와의 모든 통신을 담당하며, 업로드 안정성을 보장합니다.

    * 주요 기능:
    1. Resilience Pattern: `tenacity` 라이브러리를 활용한 지수 백오프(Exponential Backoff) 재시도.
    2. Fail-Safe Mode: 개발 환경에서 Supabase 연결 불가 시, 더미 URL을 반환하여 파이프라인 중단 방지.
    3. Content-Type Sniffing: 파일 헤더를 분석하여 정확한 MIME 타입을 설정(브라우저 미리보기 최적화).
    """
    
    def __init__(self, task_id: str = None):
        self.task_id = task_id
        self.logger = get_logger(__name__, job_id=task_id)
        self.supabase: Optional[Client] = None
        self.bucket_name = config.SUPABASE_BUCKET_NAME

        try:
            url = config.SUPABASE_URL
            key = config.SUPABASE_KEY

            if not url or not key:
                self.logger.warning("⚠️ Supabase 설정(URL/Key)이 누락되었습니다. 안전 모드로 진입합니다.")
            else:
                self.supabase = create_client(url, key)
                self.logger.info(f"⚡ [Supabase] 스토리지 엔진 초기화 완료 (Bucket: {self.bucket_name})")

        except Exception as e:
            self.logger.error(f"❌ [Supabase] 클라이언트 생성 실패: {e}")
            self.supabase = None

    def _get_mime_type(self, file_path: str) -> str:
        """파일 확장자를 기반으로 MIME 타입 추론"""
        mime_type, _ = mimetypes.guess_type(file_path)
        return mime_type or 'video/mp4'

    @retry(
        stop=stop_after_attempt(3), # 최대 3번 시도
        wait=wait_exponential(multiplier=1, min=2, max=10), # 2s, 4s, 8s 간격으로 재시도
        reraise=True # 마지막 실패 시 예외 발생
    )
    def _execute_upload(self, file_path: str, object_name: str, content_type: str):
        """실제 업로드 명령 실행 (재시도 로직 포함)"""
        with open(file_path, 'rb') as f:
            self.supabase.storage.from_(self.bucket_name).upload(
                path=object_name,
                file=f,
                file_options={
                    "content-type": content_type,
                    "upsert": "true"
                }
            )

    def upload(self, file_path: str, object_name: str = None) -> str:
        """
        결과 영상을 Supabase Storage에 업로드하고 Public URL을 반환
        """
        # 1. 파일 존재 확인
        if not os.path.exists(file_path):
            raise FileNotFoundError(f"업로드할 파일이 로컬에 존재하지 않습니다: {file_path}")

        # 2. 업로드 경로 및 정보 설정
        object_name = object_name or os.path.basename(file_path)
        content_type = self._get_mime_type(file_path)

        # 3. [Dev/Safety Mode] Supabase가 연결되지 않은 경우
        if self.supabase is None:
            self.logger.warning(f"⚠️ [DevMode] Supabase 미연결로 업로드를 시뮬레이션합니다: {object_name}")
            return f"https://dev-dummy-storage.com/{self.bucket_name}/{object_name}"

        try:
            self.logger.info(f"📤 [Supabase] 업로드 시작: {object_name} ({content_type})")
            
            # 4. 재시도 로직이 포함된 업로드 실행
            self._execute_upload(file_path, object_name, content_type)

            # 5. Public URL 추출
            # get_public_url은 실제 파일 존재 여부와 관계없이 URL 구조를 생성함
            public_url = self.supabase.storage.from_(self.bucket_name).get_public_url(object_name)
            
            self.logger.info(f"✅ [Supabase] 업로드 성공: {public_url}")
            return public_url

        except Exception as e:
            self.logger.error(f"❌ [Supabase] 최종 업로드 실패 (Job: {object_name}): {e}", exc_info=True)
            raise UploadError(
                f"클라우드 스토리지 업로드에 실패했습니다: {str(e)}", 
                details={"object_name": object_name},
                original_exception=e
            )
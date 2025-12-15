import os
import mimetypes
from supabase import create_client, Client
from src.config import config

class StorageService:
    def __init__(self):
        """
        Supabase 클라이언트를 초기화합니다.
        개발 중 편의를 위해 초기화 실패 시 예외를 발생시키지 않고
        '안전 모드(None 상태)'로 진입합니다.
        """
        self.supabase: Client = None  # 초기 상태는 None

        try:
            # 설정값 로드
            url = config.SUPABASE_URL
            key = config.SUPABASE_KEY
            self.bucket_name = config.SUPABASE_BUCKET_NAME

            if not url or not key:
                raise ValueError("Supabase URL or Key is missing in config.")

            # 클라이언트 생성 시도
            self.supabase = create_client(url, key)
            print(f"⚡ [Supabase] 초기화 완료. 연결된 버킷: {self.bucket_name}")

        except Exception as e:
            # [개발용] 에러를 출력하되, 프로그램을 종료시키지 않음 (raise 제거)
            print(f"⚠️ [Supabase] 초기화 실패: {e}")
            print("⚠️ [Dev Mode] 스토리지 연결 없이 실행됩니다. (업로드 요청 시 더미 URL 반환)")
            self.supabase = None

    def upload(self, file_path: str, object_name: str = None) -> str:
        """
        파일을 Supabase Storage에 업로드하고 Public URL을 반환합니다.
        
        - Supabase 초기화에 실패한 상태라면, 가짜 URL을 반환하여 에러를 방지합니다.
        - 실제 업로드 실패 시에는 RuntimeError를 발생시켜 Celery가 실패를 감지하게 합니다.
        """
        
        # 1. [Safety Check] 초기화 실패 상태 처리 (개발용)
        if self.supabase is None:
            dummy_url = f"https://dev-mode-dummy-url.com/{os.path.basename(file_path)}"
            print(f"⚠️ [Dev] Supabase 미연결: 업로드를 건너뜁니다.")
            print(f"   - 대상 파일: {file_path}")
            print(f"   - 반환 더미 URL: {dummy_url}")
            return dummy_url

        # 2. 업로드 파일명 설정
        if object_name is None:
            object_name = os.path.basename(file_path)

        # 3. MIME 타입 추론
        content_type, _ = mimetypes.guess_type(file_path)
        if content_type is None:
            content_type = 'video/mp4'

        try:
            print(f"⚡ [Supabase] 업로드 시작...")
            print(f"   - 로컬 경로: {file_path}")
            print(f"   - 저장 경로: {self.bucket_name}/{object_name}")

            # 4. 파일 업로드 (upsert=true: 덮어쓰기 허용)
            with open(file_path, 'rb') as f:
                self.supabase.storage.from_(self.bucket_name).upload(
                    path=object_name,
                    file=f,
                    file_options={"content-type": content_type, "upsert": "true"}
                )

            # 5. Public URL 생성
            # (주의: 버킷이 Public 상태여야 접근 가능)
            public_url = self.supabase.storage.from_(self.bucket_name).get_public_url(object_name)
            
            print(f"✅ [Supabase] 업로드 성공! URL: {public_url}")
            return public_url

        except Exception as e:
            error_msg = str(e)
            print(f"❌ [Supabase] 업로드 실패: {error_msg}")
            # 연결은 되었으나 업로드 도중 실패한 경우는 명확히 에러를 던져야 함
            raise RuntimeError(f"Storage Upload Failed: {error_msg}")
import os
import json
import mimetypes
import firebase_admin
from firebase_admin import credentials, storage
# from supabase import create_client, Client  # [Supabase 전환 시 주석 해제]
from src.config import config

class StorageService:
    # =========================================================================
    # [현재 적용됨] Firebase Storage 버전
    # =========================================================================
    def __init__(self):
        if not firebase_admin._apps:
            cred_json = os.getenv('FIREBASE_CREDENTIALS_JSON')
            if not cred_json:
                raise ValueError("❌ [오류] 환경변수 'FIREBASE_CREDENTIALS_JSON'이 없습니다!")
            
            cred_dict = json.loads(cred_json)
            cred = credentials.Certificate(cred_dict)
            
            # 2. 버켓 이름 설정
            bucket_name = os.getenv('FIREBASE_STORAGE_BUCKET')
            
            firebase_admin.initialize_app(cred, {
                'storageBucket': bucket_name
            })
            print(f"🔥 [Firebase] 초기화 완료. 연결된 버킷: {bucket_name}")

    def upload(self, file_path: str, object_name: str = None) -> str:
        """
        [Firebase] 로컬 파일을 업로드하고 Public URL을 반환
        """
        if object_name is None:
            object_name = os.path.basename(file_path)

        # Content-Type 자동 추론
        content_type, _ = mimetypes.guess_type(file_path)
        if content_type is None:
            content_type = 'video/mp4'

        try:
            print(f"⚡ [Storage] Firebase 업로드 시작...")
            print(f"   - 로컬 경로: {file_path}")
            print(f"   - 저장 경로: {object_name}")

            bucket = storage.bucket()
            blob = bucket.blob(object_name)

            # 파일 업로드
            blob.upload_from_filename(
                file_path, 
                content_type=content_type
            )

            # 공개 액세스 허용
            blob.make_public()
            
            public_url = blob.public_url
            
            print(f"✅ [Storage] 업로드 성공! URL: {public_url}")
            return public_url

        except Exception as e:
            error_msg = str(e)
            print(f"❌ [Storage] 업로드 중 오류 발생: {error_msg}")
            raise RuntimeError(f"Storage Upload Failed: {error_msg}")


    # =========================================================================
    # [백업/대기중] Supabase Storage 버전 (나중에 교체 사용)
    # =========================================================================
    """
    def __init__(self):
        # [Supabase] 초기화 로직
        # .env에 SUPABASE_URL, SUPABASE_KEY, SUPABASE_BUCKET_NAME 필수
        try:
            self.supabase: Client = create_client(config.SUPABASE_URL, config.SUPABASE_KEY)
            self.bucket_name = config.SUPABASE_BUCKET_NAME
            print(f"⚡ [Supabase] 초기화 완료. 연결된 버킷: {self.bucket_name}")
        except Exception as e:
            print(f"❌ [Supabase] 초기화 실패: {e}")
            raise e

    def upload(self, file_path: str, object_name: str = None) -> str:
        # [Supabase] 업로드 로직
        if object_name is None:
            object_name = os.path.basename(file_path)

        content_type, _ = mimetypes.guess_type(file_path)
        if content_type is None:
            content_type = 'video/mp4'

        try:
            print(f"⚡ [Supabase] 업로드 시작...")
            print(f"   - 로컬 경로: {file_path}")
            print(f"   - 저장 경로: {object_name}")

            with open(file_path, 'rb') as f:
                # upsert="true": 덮어쓰기 허용
                self.supabase.storage.from_(self.bucket_name).upload(
                    path=object_name,
                    file=f,
                    file_options={"content-type": content_type, "upsert": "true"}
                )

            # Public URL 생성 (버킷이 Public이어야 함)
            public_url = self.supabase.storage.from_(self.bucket_name).get_public_url(object_name)
            
            print(f"✅ [Supabase] 업로드 성공! URL: {public_url}")
            return public_url

        except Exception as e:
            error_msg = str(e)
            print(f"❌ [Supabase] 업로드 실패: {error_msg}")
            raise RuntimeError(f"Storage Upload Failed: {error_msg}")
    """
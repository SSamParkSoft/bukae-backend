import os
import json
import mimetypes
import firebase_admin
from firebase_admin import credentials, storage
# from supabase import create_client, Client  # [Supabase] 잠시 주석
from src.config import config

class StorageService:
    def __init__(self):
        # ---------------------------------------------------------
        # [Supabase] (임시 주석 처리)
        # self.supabase: Client = create_client(config.SUPABASE_URL, config.SUPABASE_KEY)
        # self.bucket_name = config.SUPABASE_BUCKET_NAME
        # ---------------------------------------------------------

        # [Firebase] 초기화 로직
        # 이미 초기화되어 있는지 확인 (Worker가 여러 번 init 방지)
        if not firebase_admin._apps:
            # 1. 환경변수에서 JSON 문자열을 로드하여 딕셔너리로 변환
            cred_json = os.getenv('FIREBASE_CREDENTIALS_JSON')
            if not cred_json:
                raise ValueError("FIREBASE_CREDENTIALS_JSON environment variable is missing!")
            
            cred_dict = json.loads(cred_json)
            cred = credentials.Certificate(cred_dict)
            
            # 2. 버켓 이름 설정 (gs:// 접두사 없이 이름만)
            bucket_name = os.getenv('FIREBASE_STORAGE_BUCKET')
            
            firebase_admin.initialize_app(cred, {
                'storageBucket': bucket_name
            })
            print(f"🔥 [Firebase] App Initialized. Bucket: {bucket_name}")

    def upload(self, file_path: str, object_name: str = None) -> str:
        """
        로컬 파일을 Storage에 업로드하고 Public URL을 반환
        """
        if object_name is None:
            object_name = os.path.basename(file_path)

        # Content-Type 자동 추론
        content_type, _ = mimetypes.guess_type(file_path)
        if content_type is None:
            content_type = 'video/mp4'

        try:
            print(f"⚡ [Storage] Uploading {object_name}...")

            # ---------------------------------------------------------
            # [Supabase] (임시 주석 처리)
            # with open(file_path, 'rb') as f:
            #     self.supabase.storage.from_(self.bucket_name).upload(
            #         path=object_name,
            #         file=f,
            #         file_options={"content-type": content_type, "upsert": "true"}
            #     )
            # public_url = self.supabase.storage.from_(self.bucket_name).get_public_url(object_name)
            # ---------------------------------------------------------

            # [Firebase] 업로드 로직
            bucket = storage.bucket()
            blob = bucket.blob(object_name)

            # 파일 업로드 (메타데이터 설정 포함)
            blob.upload_from_filename(
                file_path, 
                content_type=content_type
            )

            # 공개 액세스 허용 (Make Public)
            blob.make_public()
            
            # Public URL 반환
            public_url = blob.public_url
            
            print(f"✅ [Storage] Upload Success: {public_url}")
            return public_url

        except Exception as e:
            error_msg = str(e)
            print(f"❌ [Storage Error] {error_msg}")
            raise RuntimeError(f"Storage Upload Failed: {error_msg}")
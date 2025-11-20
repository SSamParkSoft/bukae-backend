import os
import logging
import json
import firebase_admin
from firebase_admin import credentials, storage

logger = logging.getLogger(__name__)


def initialize_firebase():
    """Firebase Admin SDK를 초기화합니다.

    환경 변수 `FIREBASE_CREDENTIALS_JSON` 과 `FIREBASE_STORAGE_BUCKET`을
    사용하여 Firebase 앱을 설정합니다. 이미 앱이 초기화된 경우에는
    아무 작업도 수행하지 않습니다.
    """
    if not firebase_admin._apps:
        cred = None
        # 1. 환경 변수에서 인증 정보 로드 시도
        firebase_creds_json = os.getenv("FIREBASE_CREDENTIALS_JSON")
        if firebase_creds_json:
            try:
                creds_dict = json.loads(firebase_creds_json)
                cred = credentials.Certificate(creds_dict)
                logger.info("환경 변수에서 Firebase 인증 정보를 로드합니다.")
            except json.JSONDecodeError as e:
                logger.error(f"FIREBASE_CREDENTIALS_JSON 환경 변수 파싱 오류: {e}")
                return
        else:
            logger.error("FIREBASE_CREDENTIALS_JSON 환경 변수가 설정되지 않았습니다. Firebase 기능이 비활성화됩니다.")
            return

        # Firebase 앱 초기화
        if cred:
            storage_bucket_url = os.getenv("FIREBASE_STORAGE_BUCKET")
            if not storage_bucket_url:
                logger.error("FIREBASE_STORAGE_BUCKET 환경 변수가 설정되지 않았습니다.")
                return
                
            firebase_admin.initialize_app(cred, {
                "storageBucket": storage_bucket_url
            })
            logger.info("✅ Firebase Admin SDK 초기화 완료")


def upload_to_firebase(file_path: str, destination_blob_name: str) -> str:
    """파일을 Firebase Storage에 업로드하고 공개 URL을 반환합니다.

    업로드 전 `initialize_firebase`를 호출하여 SDK가 초기화되었는지 확인합니다.
    파일을 업로드한 후, 해당 파일을 공개(public)로 설정하여 누구나 접근할 수
    있는 URL을 생성하고 반환합니다.

    Args:
        file_path (str): 업로드할 로컬 파일의 경로.
        destination_blob_name (str): Firebase Storage에 저장될 파일의 이름 및 경로.

    Returns:
        str: 업로드된 파일의 공개 URL.

    Raises:
        RuntimeError: Firebase SDK가 제대로 초기화되지 않았을 경우 발생합니다.
        Exception: 파일 업로드 또는 공개 설정 과정에서 발생하는 모든 예외.
    """
    # initialize_firebase() # 함수 호출 시 초기화 보장 (제거됨)

    try:
        if not firebase_admin._apps:
            raise RuntimeError("Firebase가 초기화되지 않았습니다. 환경 변수를 확인하세요.")

        bucket = storage.bucket()
        blob = bucket.blob(destination_blob_name)

        blob.upload_from_filename(file_path)
        blob.make_public()

        logger.info(f"✅ Firebase 업로드 완료: {blob.public_url}")
        return blob.public_url

    except Exception as e:
        logger.error(f"❌ Firebase 업로드 실패: {e}")
        raise

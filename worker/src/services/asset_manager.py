import requests
import shutil
import os
import mimetypes
from pathlib import Path
from src.config import config

class AssetManager:
    def __init__(self, task_id: str):
        self.task_id = task_id
        # 작업별 격리된 임시 폴더 생성 (/workspace/temp/task_uuid)
        self.work_dir = Path(config.TEMP_DIR) / task_id
        self.images_dir = self.work_dir / "images"
        self.audio_dir = self.work_dir / "audio"
        self._setup_directories()

    def _setup_directories(self):
        self.images_dir.mkdir(parents=True, exist_ok=True)
        self.audio_dir.mkdir(parents=True, exist_ok=True)

    def download_image(self, url: str, index: int) -> str:
        """이미지 다운로드 및 저장 (순서 보장을 위해 index 사용)"""
        try:
            response = requests.get(url, stream=True, timeout=15)
            response.raise_for_status()
            
            # URL에서 확장자 추출 시도, 없으면 Content-Type 확인, 그것도 없으면 .png
            ext = os.path.splitext(url)[1]
            if not ext:
                content_type = response.headers.get('content-type')
                ext = mimetypes.guess_extension(content_type) or ".png"

            filename = f"{index:03d}{ext}"
            save_path = self.images_dir / filename

            with open(save_path, 'wb') as f:
                for chunk in response.iter_content(chunk_size=8192):
                    f.write(chunk)
            
            return str(save_path)
        except Exception as e:
            print(f"⚠️ Failed to download image: {url} -> {e}")
            raise RuntimeError(f"Image Download Failed: {url}")

    def download_audio(self, url: str) -> str:
        """BGM/Audio 다운로드"""
        if not url: return None
        try:
            # 확장자 추출 로직은 이미지와 동일하게 처리 가능하나 여기선 mp3 고정 가정
            filename = "bgm.mp3" 
            save_path = self.audio_dir / filename
            
            response = requests.get(url, stream=True, timeout=30)
            response.raise_for_status()

            with open(save_path, 'wb') as f:
                for chunk in response.iter_content(chunk_size=8192):
                    f.write(chunk)
            
            return str(save_path)
        except Exception as e:
            print(f"⚠️ Failed to download audio: {url} -> {e}")
            return None # 오디오 실패는 치명적이지 않다면 None 반환 (선택사항)

    def cleanup(self):
        """작업 완료 후 임시 디렉토리 전체 삭제"""
        if self.work_dir.exists():
            try:
                shutil.rmtree(self.work_dir)
                print(f"🧹 [Cleanup] Removed {self.work_dir}")
            except Exception as e:
                print(f"⚠️ Cleanup failed: {e}")
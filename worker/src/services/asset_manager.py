import os
import shutil
import requests
import uuid
from pathlib import Path
from src.config import config

class AssetManager:
    def __init__(self, task_id: str):
        self.task_id = task_id
        # 작업별 고유 폴더 생성 (/workspace/temp/task_1234)
        self.work_dir = Path(config.TEMP_DIR) / task_id
        self.images_dir = self.work_dir / "images"
        self.audio_dir = self.work_dir / "audio"
        self._setup_directories()

    def _setup_directories(self):
        self.images_dir.mkdir(parents=True, exist_ok=True)
        self.audio_dir.mkdir(parents=True, exist_ok=True)

    def download_file(self, url: str, file_type: str, index: int = 0) -> str:
        """URL에서 파일을 다운로드하고 로컬 경로 반환"""
        try:
            response = requests.get(url, stream=True, timeout=10)
            response.raise_for_status()
            
            # 확장자 추출 (없으면 기본값 설정)
            ext = os.path.splitext(url)[1] or (".png" if file_type == "image" else ".mp3")
            filename = f"{index:03d}{ext}"
            
            save_dir = self.images_dir if file_type == "image" else self.audio_dir
            save_path = save_dir / filename

            with open(save_path, 'wb') as f:
                for chunk in response.iter_content(chunk_size=8192):
                    f.write(chunk)
            
            return str(save_path)
        except Exception as e:
            raise RuntimeError(f"Failed to download asset: {url}") from e

    def cleanup(self):
        """작업 완료 후 임시 파일 삭제"""
        if self.work_dir.exists():
            shutil.rmtree(self.work_dir)
            print(f"🧹 [Cleanup] Removed {self.work_dir}")
import requests
import shutil
import os
import mimetypes
import logging
from pathlib import Path
from src.config import config

logger = logging.getLogger(__name__)

class AssetManager:
    def __init__(self, task_id: str):
        self.task_id = task_id
        self.work_dir = Path(config.TEMP_DIR) / task_id
        self.images_dir = self.work_dir / "images"
        self.audio_dir = self.work_dir / "audio"
        self._setup_directories()

    def _setup_directories(self):
        try:
            self.images_dir.mkdir(parents=True, exist_ok=True)
            self.audio_dir.mkdir(parents=True, exist_ok=True)
            logger.debug(f"📂 [AssetManager] 작업 디렉토리 생성: {self.work_dir}")
        except Exception as e:
            logger.error(f"❌ [AssetManager] 디렉토리 생성 실패: {e}")
            raise e

    def download_image(self, url: str, index: int) -> str:
        logger.info(f"⬇️ [AssetManager] 이미지 다운로드 시작 ({index}번): {url}")
        try:
            response = requests.get(url, stream=True, timeout=15)
            response.raise_for_status()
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
            logger.error(f"❌ [AssetManager] 이미지 다운로드 실패: {e}")
            raise RuntimeError(f"Image Download Failed: {url}")

    def download_audio(self, url: str) -> str:
        """배경음악(BGM) 다운로드"""
        if not url: return None
        logger.info(f"🎵 [AssetManager] 오디오(BGM) 다운로드 시작: {url}")
        try:
            response = requests.get(url, stream=True, timeout=30)
            response.raise_for_status()
            ext = os.path.splitext(url)[1] or ".mp3"
            filename = f"bgm{ext}"
            save_path = self.audio_dir / filename
            with open(save_path, 'wb') as f:
                for chunk in response.iter_content(chunk_size=8192):
                    f.write(chunk)
            return str(save_path)
        except Exception as e:
            logger.warning(f"⚠️ [AssetManager] 오디오 다운로드 실패: {e}")
            return None

    def download_voice(self, url: str, index: int) -> str:
        """[추가] 각 씬별 나레이션(Voice) 다운로드"""
        if not url: return None
        logger.info(f"🎤 [AssetManager] 씬 {index} 음성 다운로드 시작: {url}")
        try:
            response = requests.get(url, stream=True, timeout=20)
            response.raise_for_status()
            ext = os.path.splitext(url)[1] or ".mp3"
            filename = f"voice_{index:03d}{ext}"
            save_path = self.audio_dir / filename
            with open(save_path, 'wb') as f:
                for chunk in response.iter_content(chunk_size=8192):
                    f.write(chunk)
            return str(save_path)
        except Exception as e:
            logger.error(f"❌ [AssetManager] 씬 {index} 음성 다운로드 실패: {e}")
            return None

    def cleanup(self):
        if self.work_dir.exists():
            try:
                shutil.rmtree(self.work_dir)
                logger.info(f"🧹 [AssetManager] 임시 파일 정리 완료: {self.work_dir}")
            except Exception as e:
                logger.warning(f"⚠️ [AssetManager] 임시 파일 삭제 실패: {e}")
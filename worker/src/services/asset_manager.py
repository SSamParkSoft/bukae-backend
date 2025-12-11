import requests
import shutil
import os
import mimetypes
import logging
from pathlib import Path
from src.config import config

# 로거 설정
logger = logging.getLogger(__name__)

class AssetManager:
    """
    작업(Task) 수행에 필요한 리소스(이미지, 오디오)를 다운로드하고 관리하는 클래스입니다.
    작업별로 고유한 임시 디렉토리를 생성하고, 작업이 끝나면 정리(Cleanup)합니다.
    """

    def __init__(self, task_id: str):
        self.task_id = task_id
        # 작업별 격리된 임시 폴더 생성 (/workspace/temp/{task_id})
        self.work_dir = Path(config.TEMP_DIR) / task_id
        self.images_dir = self.work_dir / "images"
        self.audio_dir = self.work_dir / "audio"
        self._setup_directories()

    def _setup_directories(self):
        """임시 디렉토리 생성"""
        try:
            self.images_dir.mkdir(parents=True, exist_ok=True)
            self.audio_dir.mkdir(parents=True, exist_ok=True)
            logger.debug(f"📂 [AssetManager] 작업 디렉토리 생성: {self.work_dir}")
        except Exception as e:
            logger.error(f"❌ [AssetManager] 디렉토리 생성 실패: {e}")
            raise e

    def download_image(self, url: str, index: int) -> str:
        """
        이미지 다운로드 및 저장 (순서 보장을 위해 index 사용)
        """
        logger.info(f"⬇️ [AssetManager] 이미지 다운로드 시작 ({index}번): {url}")
        
        try:
            response = requests.get(url, stream=True, timeout=15)
            response.raise_for_status()
            
            # 확장자 추론: URL -> Content-Type -> 기본값(.png)
            ext = os.path.splitext(url)[1]
            if not ext:
                content_type = response.headers.get('content-type')
                ext = mimetypes.guess_extension(content_type) or ".png"

            # 파일명: 000.jpg, 001.png ...
            filename = f"{index:03d}{ext}"
            save_path = self.images_dir / filename

            with open(save_path, 'wb') as f:
                for chunk in response.iter_content(chunk_size=8192):
                    f.write(chunk)
            
            logger.debug(f"   - 이미지 저장 완료: {save_path}")
            return str(save_path)

        except Exception as e:
            logger.error(f"❌ [AssetManager] 이미지 다운로드 실패 (URL: {url}): {e}", exc_info=True)
            raise RuntimeError(f"Image Download Failed: {url}")

    def download_audio(self, url: str) -> str:
        """
        BGM/Audio 다운로드
        """
        if not url: 
            return None
            
        logger.info(f"🎵 [AssetManager] 오디오(BGM) 다운로드 시작: {url}")
        
        try:
            response = requests.get(url, stream=True, timeout=30)
            response.raise_for_status()

            # [개선] 오디오도 확장자 추론 로직 적용 (mp3 고정 X)
            ext = os.path.splitext(url)[1]
            if not ext:
                content_type = response.headers.get('content-type')
                ext = mimetypes.guess_extension(content_type) or ".mp3"

            filename = f"bgm{ext}"
            save_path = self.audio_dir / filename

            with open(save_path, 'wb') as f:
                for chunk in response.iter_content(chunk_size=8192):
                    f.write(chunk)
            
            logger.debug(f"   - 오디오 저장 완료: {save_path}")
            return str(save_path)

        except Exception as e:
            logger.warning(f"⚠️ [AssetManager] 오디오 다운로드 실패 (무시하고 진행): {e}")
            return None # 오디오 실패는 치명적이지 않다면 None 반환

    def cleanup(self):
        """작업 완료 후 임시 디렉토리 전체 삭제"""
        if self.work_dir.exists():
            try:
                shutil.rmtree(self.work_dir)
                logger.info(f"🧹 [AssetManager] 임시 파일 정리 완료: {self.work_dir}")
            except Exception as e:
                logger.warning(f"⚠️ [AssetManager] 임시 파일 삭제 실패: {e}")
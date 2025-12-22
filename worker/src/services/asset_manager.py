import requests
import shutil
import os
import mimetypes
import logging
from pathlib import Path
from typing import Optional
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry
from src.config import config

logger = logging.getLogger(__name__)

class AssetManager:
    """
    [현업 실무급 리소스 관리자]
    - Connection Pooling: 세션 재사용을 통한 핸드쉐이크 비용 감소
    - Exponential Backoff Retry: 네트워크 불안정 시 자동 재시도
    - Atomic Write: 다운로드 중 에러 발생 시 불완전한 파일 방지
    - 확장성 있는 다운로드 로직: 이미지, BGM, 보이스 통합 처리
    """
    
    def __init__(self, task_id: str):
        self.task_id = task_id
        self.work_dir = Path(config.TEMP_DIR) / task_id
        self.images_dir = self.work_dir / "images"
        self.audio_dir = self.work_dir / "audio"
        
        # HTTP 세션 초기화 및 재시도 전략 설정
        self.session = self._setup_session()
        self._setup_directories()

    def _setup_session(self) -> requests.Session:
        """네트워크 복원력을 위한 세션 및 재시도 어댑터 설정"""
        session = requests.Session()
        retry_strategy = Retry(
            total=3,                # 최대 3회 재시도
            backoff_factor=1,      # 재시도 간격: 1s, 2s, 4s...
            status_forcelist=[429, 500, 502, 503, 504], # 해당 에러 시 재시도
            allowed_methods=["HEAD", "GET", "OPTIONS"]
        )
        adapter = HTTPAdapter(max_retries=retry_strategy)
        session.mount("http://", adapter)
        session.mount("https://", adapter)
        return session

    def _setup_directories(self):
        """작업 디렉토리의 안전한 생성"""
        try:
            self.images_dir.mkdir(parents=True, exist_ok=True)
            self.audio_dir.mkdir(parents=True, exist_ok=True)
            logger.debug(f"📂 [AssetManager] 작업 디렉토리 준비 완료: {self.work_dir}")
        except Exception as e:
            logger.error(f"❌ [AssetManager] 디렉토리 생성 실패: {e}")
            raise OSError(f"Failed to create workspace: {self.work_dir}")

    def _download_file(self, url: str, save_path: Path, timeout: int = 20) -> str:
        """
        내부 통합 다운로드 헬퍼
        - 원자적 파일 저장: .tmp 확장자로 받고 완료 후 rename
        """
        tmp_path = save_path.with_suffix(save_path.suffix + ".tmp")
        
        try:
            with self.session.get(url, stream=True, timeout=timeout) as r:
                r.raise_for_status()
                
                # 확장자가 없는 경우 Content-Type으로 추론
                if not save_path.suffix:
                    content_type = r.headers.get('Content-Type', '')
                    ext = mimetypes.guess_extension(content_type.split(';')[0]) or ".bin"
                    save_path = save_path.with_suffix(ext)
                    tmp_path = save_path.with_suffix(ext + ".tmp")

                with open(tmp_path, 'wb') as f:
                    # 8KB 단위로 청크 처리하여 메모리 효율성 확보
                    for chunk in r.iter_content(chunk_size=8192):
                        if chunk:
                            f.write(chunk)
            
            # 다운로드 완료 후 최종 파일명으로 변경 (Atomic operation)
            tmp_path.replace(save_path)
            return str(save_path)

        except Exception as e:
            if tmp_path.exists():
                tmp_path.unlink() # 실패한 임시 파일 제거
            logger.error(f"❌ [AssetManager] 다운로드 실패 ({url}): {e}")
            raise RuntimeError(f"Download failed for {url}")

    def download_image(self, url: str, index: int) -> str:
        """이미지 리소스 다운로드"""
        logger.info(f"⬇️ [AssetManager] 이미지 다운로드 ({index}번): {url}")
        # 파일명 패딩(001, 002...)을 통해 FFmpeg 정렬 안정성 확보
        filename = f"{index:03d}"
        save_path = self.images_dir / filename
        return self._download_file(url, save_path, timeout=15)

    def download_audio(self, url: str, prefix: str = "bgm") -> Optional[str]:
        """BGM 리소스 다운로드 (실패 시 None 반환 및 경고 로그)"""
        if not url: return None
        logger.info(f"🎵 [AssetManager] BGM 다운로드: {url}")
        save_path = self.audio_dir / f"{prefix}.mp3"
        try:
            return self._download_file(url, save_path, timeout=30)
        except Exception:
            logger.warning(f"⚠️ [AssetManager] BGM 다운로드 실패 (작업 계속 진행)")
            return None

    def download_voice(self, url: str, index: int) -> Optional[str]:
        """각 씬별 TTS 음성 다운로드"""
        if not url: return None
        logger.info(f"🎤 [AssetManager] 씬 {index} 음성 다운로드: {url}")
        save_path = self.audio_dir / f"voice_{index:03d}.mp3"
        return self._download_file(url, save_path, timeout=20)

    def cleanup(self):
        """세션 종료 및 임시 디렉토리 완전 삭제"""
        self.session.close() # 세션 명시적 종료
        if self.work_dir.exists():
            try:
                shutil.rmtree(self.work_dir)
                logger.info(f"🧹 [AssetManager] 작업 디렉토리 정리 완료: {self.work_dir}")
            except Exception as e:
                logger.warning(f"⚠️ [AssetManager] 정리 실패: {e}")
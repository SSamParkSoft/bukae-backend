import requests
import shutil
import os
import mimetypes
import logging
import hashlib
from pathlib import Path
from typing import Optional
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry
from src.config import config
from src.logger import get_logger
from src.exceptions import AssetDownloadError, ErrorCode, WorkerError
from PIL import Image

# Removed global logger to use instance-specific logger with job_id


class AssetManager:
    """
    [Resilient Resource Manager]
    외부 자원(이미지, 오디오) 다운로드 시 발생할 수 있는 모든 네트워크 장애와 리소스 문제를 방어합니다.

    * 핵심 패턴:
    1. Connection Pooling: `requests.Session`을 유지하여 TCP 핸드쉐이크 비용 최소화.
    2. Active Retry: 5xx, 429 에러 발생 시 Exponential Backoff 전략으로 자동 복구.
    3. Atomic File Write: `.tmp` 파일로 저장 후 완료 시 Atomic Rename하여 파일 손상 원천 차단.
    4. OOM Guard: 이미지 다운로드 직후 즉시 리사이징하여 FFmpeg 로드 시 메모리 폭발 방지.
    """
    
    
    def __init__(self, task_id: str):
        self.task_id = task_id
        self.logger = get_logger(__name__, job_id=task_id)
        self.work_dir = Path(config.TEMP_DIR) / task_id
        self.cache_dir = Path(config.CACHE_DIR)
        self.images_dir = self.work_dir / "images"
        self.audio_dir = self.work_dir / "audio"
        
        # HTTP 세션 초기화 및 재시도 전략 설정
        self.session = self._setup_session()
        self._setup_directories()

    def _get_cache_key(self, url: str) -> str:
        """URL 기반 MD5 해시 키 생성"""
        return hashlib.md5(url.encode('utf-8')).hexdigest()

    def get_cached_asset(self, url: str, suffix_hint: str = ".mp3") -> Optional[str]:
        """
        [Cache Strategy]
        1. Check: CACHE_DIR/{hash} 존재 확인
        2. Hit: 캐시 파일 경로 반환
        3. Miss: 다운로드 -> CACHE_DIR/{hash} 저장 -> 반환
        """
        if not url: return None
        
        cache_key = self._get_cache_key(url)
        # 캐시 디렉토리 내에 해당 키로 시작하는 파일 검색 (확장자 무관)
        cached_files = list(self.cache_dir.glob(f"{cache_key}*"))
        
        # [HIT] 캐시 발견
        if cached_files:
            cached_path = cached_files[0]
            self.logger.info(f"📦 [Cache-Hit] 자산 캐시 사용: {cached_path.name}")
            return str(cached_path)
            
        # [MISS] 다운로드 및 캐싱
        self.logger.info(f"📥 [Cache-Miss] 자산 다운로드 시작: {url}")
        try:
            # 임시 다운로드 경로 (.tmp)
            temp_name = f"{cache_key}{suffix_hint}.tmp"
            temp_path = self.cache_dir / "temp" / temp_name
            temp_path.parent.mkdir(parents=True, exist_ok=True)
            
            # Atomic Download (다운로드 중 깨짐 방지)
            with self.session.get(url, stream=True, timeout=30) as r:
                r.raise_for_status()
                with open(temp_path, 'wb') as f:
                     for chunk in r.iter_content(chunk_size=8192):
                         if chunk: f.write(chunk)
            
            # 최종 캐시 경로 (확장자 유지)
            # URL이나 Content-Type에서 확장자를 추론하면 좋으나, 
            # 일단 suffix_hint를 신뢰하거나 .bin으로 저장
            final_path = self.cache_dir / f"{cache_key}{suffix_hint}"
            
            # Atomic Move (temp -> final)
            temp_path.replace(final_path)
            self.logger.info(f"💾 [Cache-Save] 캐시 저장 완료: {final_path}")
            
            return str(final_path)
            
        except Exception as e:
            self.logger.warning(f"⚠️ [Cache-Fail] 캐싱 실패 (임시 파일 사용 안함): {e}")
            # 캐싱 실패 시 cleanup
            if 'temp_path' in locals() and temp_path.exists():
                temp_path.unlink()
            return None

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
            self.cache_dir.mkdir(parents=True, exist_ok=True)
            self.logger.debug(f"📂 [AssetManager] 작업 디렉토리 준비 완료: {self.work_dir}")
        except Exception as e:
            self.logger.error(f"❌ [AssetManager] 디렉토리 생성 실패: {e}")
            raise OSError(f"작업 디렉토리 생성 실패: {self.work_dir}")

    def _download_file(self, url: str, save_path: Path, timeout: int = 20) -> str:
        """
        [Atomic Download Helper]
        파일을 안전하게 저장하기 위해 'Write-to-Temp-and-Rename' 패턴을 사용합니다.
        
        * 프로세스:
        1. `filename.tmp`로 스트림 다운로드 (청크 단위 쓰기).
        2. 다운로드 완료 후 `filename.ext`로 이름 변경 (OS 레벨의 Atomic Operation).
        * 효과: 다운로드 중 프로세스가 죽거나 끊겨도 손상된(corrupted) 파일이 남지 않음.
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

        except requests.exceptions.HTTPError as e:
            # 404, 403 등 클라이언트 에러는 재시도 불필요 (Fatal)
            status_code = e.response.status_code
            if 400 <= status_code < 500:
                 self.logger.error(f"❌ [AssetManager] 리소스 접근 불가 (Status: {status_code}): {url}")
                 raise AssetDownloadError(
                     f"리소스를 찾을 수 없습니다: {url}", 
                     code=ErrorCode.AST_FILE_NOT_FOUND,
                     details={"url": url, "status": status_code},
                     retryable=False,
                     original_exception=e
                 )
            # 500번대 서버 에러는 재시도 (Retryable)
            self.logger.error(f"❌ [AssetManager] 서버 오류 (Status: {status_code}): {url}")
            raise AssetDownloadError(
                f"리소스 서버 오류: {url}",
                code=ErrorCode.AST_DOWNLOAD_FAILED,
                details={"url": url, "status": status_code},
                retryable=True,
                original_exception=e
            )

        except Exception as e:
            # 기타 네트워크 에러 등은 기본적으로 재시도
            if tmp_path.exists():
                tmp_path.unlink() 
            self.logger.error(f"❌ [AssetManager] 다운로드 실패 ({url}): {e}")
            raise AssetDownloadError(
                f"리소스 다운로드 중 예기치 않은 오류: {url}", 
                code=ErrorCode.AST_DOWNLOAD_FAILED,
                details={"url": url},
                original_exception=e
            )

    def download_image(self, url: str, index: int) -> str:
        """이미지 리소스 다운로드"""
        self.logger.info(f"⬇️ [AssetManager] 이미지 다운로드 ({index}번): {url}")
        # 파일명 패딩(001, 002...)을 통해 FFmpeg 정렬 안정성 확보
        filename = f"{index:03d}"
        save_path = self.images_dir / filename
        
        # 1. 원본 다운로드
        downloaded_path = self._download_file(url, save_path, timeout=15)
        
        # 2. [안전 모드] 메모리 최적화를 위한 리사이징 (Fail-Safe 적용)
        return str(self._optimize_image(Path(downloaded_path)))

    def _optimize_image(self, path: Path) -> Path:
        """
        [메모리 안전 장치]
        - 목적: FFmpeg가 4K/8K 이미지를 로드하다가 OOM(Out Of Memory)으로 죽는 것을 방지
        - 전략: 1920x1920 초과 시 리사이징 수행
        - 안정성: Pillow 처리 실패 시 원본 경로를 그대로 반환하여 파이프라인 중단 방지
        """
        try:
            with Image.open(path) as img:
                # 리사이징이 필요한 경우에만 처리 (불필요한 I/O 방지)
                if img.width > 1920 or img.height > 1920:
                    # [Fix] 투명도(Alpha) 보존 로직
                    # RGBA, LA 모드이거나 info에 transparency가 있는 경우 PNG 유지
                    is_transparent = img.mode in ('RGBA', 'LA') or 'transparency' in img.info
                    
                    if is_transparent:
                         self.logger.info("   🎨 [Alpha-Preserve] 투명 이미지 감지 -> PNG 포맷 유지")
                         # LANCZOS 리사이징 (RGBA 유지)
                         img.thumbnail((1920, 1920), Image.Resampling.LANCZOS)
                         
                         new_path = path.with_suffix(".opt.png")
                         img.save(new_path, format='PNG', optimize=True)
                    else:
                         self.logger.info("   🖼️ [Standard] 불투명 이미지 -> JPG 변환 및 압축")
                         # P 모드(팔레트) 등은 JPEG 저장 시 오류 발생 가능 -> RGB 변환
                         img = img.convert('RGB')
                         # 화질 저하를 최소화하며 리사이징 (LANCZOS 필터)
                         img.thumbnail((1920, 1920), Image.Resampling.LANCZOS)
                         
                         new_path = path.with_suffix(".opt.jpg")
                         img.save(new_path, quality=90, optimize=True)
                    
                    # 원본 삭제하여 디스크 공간 확보
                    try:
                        os.remove(path)
                    except OSError:
                        pass # 삭제 실패는 무시
                        
                    return new_path
                    
        except Exception as e:
            # 💥 최악의 경우에도 시스템이 멈추지 않도록 원본 반환 (Fail-Safe)
            self.logger.warning(f"⚠️ [AssetManager] 이미지 최적화 실패 (원본 사용): {e}")
            
        return path

    def download_audio(self, url: str, prefix: str = "bgm") -> Optional[str]:
        """BGM 리소스 다운로드 (캐시 적용)"""
        # 1. 캐시 시도
        cached = self.get_cached_asset(url, ".mp3")
        if cached: return cached
        
        # 2. 캐시 실패 시(예: 권한 문제 등) 기존 로직으로 폴백
        self.logger.warning("⚠️ [Cache-Fallback] 캐시 실패로 일반 다운로드 전환")
        if not url: return None
        save_path = self.audio_dir / f"{prefix}.mp3"
        try:
            return self._download_file(url, save_path, timeout=30)
        except Exception as e:
            self.logger.warning(f"⚠️ [AssetManager] BGM 다운로드 실패 (작업 계속 진행): {e}")
            return None

    def download_voice(self, url: str, index: int) -> Optional[str]:
        """
        각 씬별 TTS 음성 다운로드
        - TTS는 매번 내용이 바뀌므로 캐싱 효율이 낮아 기존 방식 유지 (또는 캐싱 적용 가능)
        - 일단은 기존 방식 유지 (Unique하다고 가정)
        """
        if not url: return None
        self.logger.info(f"🎤 [AssetManager] 씬 {index} 음성 다운로드: {url}")
        save_path = self.audio_dir / f"voice_{index:03d}.mp3"
        return self._download_file(url, save_path, timeout=20)

    def download_sound_effect(self, url: str, index: int) -> Optional[str]:
        """효과음(SFX) 다운로드 (캐시 적용)"""
        # 1. 캐시 시도
        cached = self.get_cached_asset(url, ".mp3")
        if cached: return cached
        
        # 2. 폴백
        if not url: return None
        self.logger.info(f"🔔 [AssetManager] 씬 {index} 효과음 다운로드 (No Cache): {url}")
        save_path = self.audio_dir / f"sfx_{index:03d}.mp3"
        return self._download_file(url, save_path, timeout=20)

    def download_video(self, url: str, index: int) -> Optional[str]:
        """
        [Video Asset] 사용자 업로드 비디오 다운로드
        - 용량이 클 수 있으므로 캐싱 필수
        """
        if not url: return None
        
        # 1. 캐시 시도 (동영상은 보통 mp4/mov)
        cached = self.get_cached_asset(url, ".mp4")
        if cached: return cached
        
        # 2. 폴백
        self.logger.info(f"🎥 [AssetManager] 씬 {index} 비디오 다운로드 (No Cache): {url}")
        save_path = self.work_dir / f"video_{index:03d}.mp4"
        return self._download_file(url, save_path, timeout=60) # 비디오는 시간 더 줌

    def cleanup(self):
        """세션 종료 및 임시 디렉토리 완전 삭제"""
        self.session.close() # 세션 명시적 종료
        if self.work_dir.exists():
            try:
                shutil.rmtree(self.work_dir)
                self.logger.info(f"🧹 [AssetManager] 작업 디렉토리 정리 완료: {self.work_dir}")
            except Exception as e:
                self.logger.warning(f"⚠️ [AssetManager] 정리 실패: {e}")
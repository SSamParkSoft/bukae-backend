from enum import Enum, auto
from typing import Optional, Dict, Any

class ErrorCode(Enum):
    """
    [에러 코드 정의]
    시스템에서 발생할 수 있는 모든 에러를 고유 코드로 식별합니다.
    형식: 카테고리(3) + 상세코드(동적)
    """
    # 시스템/기타 (000~)
    SYS_INTERNAL_ERROR = "SYS_000"
    SYS_TIMEOUT = "SYS_001"
    
    # 데이터/요청 (100~)
    DAT_INVALID_PAYLOAD = "DAT_100"
    
    # 리소스/다운로드 (200~)
    AST_DOWNLOAD_FAILED = "AST_200" # 일반적인 다운로드 실패
    AST_FILE_NOT_FOUND = "AST_201"  # 404, 403 등 리소스 부재 (재시도 불필요)
    
    # 렌더링/FFmpeg (300~)
    RND_FFMPEG_ERROR = "RND_300"
    
    # 합성/Composition (400~)
    CMP_COMPOSITION_ERROR = "CMP_400"
    
    # 스토리지/업로드 (500~)
    STG_UPLOAD_FAILED = "STG_500"


class WorkerError(Exception):
    """
    [워커 최상위 예외]
    모든 워커 관련 커스텀 예외의 부모 클래스입니다.
    
    :param code: ErrorCode 열거형 값
    :param message: 사람이 읽을 수 있는 상세 에러 메시지
    :param details: 디버깅을 위한 추가 컨텍스트 (URL, Scene ID 등)
    :param retryable: 재시도 가능 여부 (None일 경우 ErrorCode의 기본 정책을 따름)
    :param original_exception: 원인 예외 (Chained Exception)
    """
    def __init__(
        self, 
        code: ErrorCode, 
        message: str, 
        details: Optional[Dict[str, Any]] = None,
        retryable: Optional[bool] = None,
        original_exception: Exception = None
    ):
        super().__init__(message)
        self.code = code
        self.message = message
        self.details = details or {}
        self.original_exception = original_exception
        
        # 재시도 가능 여부 결정 로직
        if retryable is not None:
            self.retryable = retryable
        else:
            self.retryable = self._determine_retryability(code)

    def _determine_retryability(self, code: ErrorCode) -> bool:
        """에러 코드를 기반으로 기본 재시도 정책을 결정합니다."""
        # 재시도 불가능한 치명적 에러 목록
        FATAL_CODES = {
            ErrorCode.DAT_INVALID_PAYLOAD,
            ErrorCode.AST_FILE_NOT_FOUND, # 파일이 없는데 재시도해봤자 의미 없음
            ErrorCode.RND_FFMPEG_ERROR,   # 인자값 문제일 확률 높음 (일시적 오류 제외)
        }
        return code not in FATAL_CODES

    def to_dict(self) -> Dict[str, Any]:
        """로그나 API 응답을 위한 직렬화"""
        return {
            "code": self.code.value,
            "message": self.message,
            "retryable": self.retryable,
            "details": self.details
        }


class InvalidPayloadError(WorkerError):
    """[데이터 유효성 에러] 작업 요청 데이터가 규격에 맞지 않음"""
    def __init__(self, message: str, details: Dict = None, original_exception: Exception = None):
        super().__init__(
            code=ErrorCode.DAT_INVALID_PAYLOAD,
            message=message,
            details=details,
            original_exception=original_exception
        )

class AssetDownloadError(WorkerError):
    """[리소스 다운로드 에러] 외부 리소스 접근 실패"""
    def __init__(self, message: str, code: ErrorCode = ErrorCode.AST_DOWNLOAD_FAILED, details: Dict = None, retryable: bool = None, original_exception: Exception = None):
        super().__init__(
            code=code,
            message=message,
            details=details,
            retryable=retryable,
            original_exception=original_exception
        )

class RenderingError(WorkerError):
    """[렌더링 에러] FFmpeg 씬 생성 실패"""
    def __init__(self, message: str, details: Dict = None, retryable: bool = False, original_exception: Exception = None):
        super().__init__(
            code=ErrorCode.RND_FFMPEG_ERROR,
            message=message,
            details=details,
            original_exception=original_exception,
            retryable=retryable # 기본값 False, 하지만 OOM 등 시스템 이슈일 경우 True로 오버라이드 가능
        )

class CompositionError(WorkerError):
    """[합성 에러] 최종 영상 처리 실패"""
    def __init__(self, message: str, details: Dict = None, original_exception: Exception = None):
        super().__init__(
            code=ErrorCode.CMP_COMPOSITION_ERROR,
            message=message,
            details=details,
            original_exception=original_exception
        )

class UploadError(WorkerError):
    """[업로드 에러] 스토리지 업로드 실패"""
    def __init__(self, message: str, details: Dict = None, original_exception: Exception = None):
        super().__init__(
            code=ErrorCode.STG_UPLOAD_FAILED,
            message=message,
            details=details,
            original_exception=original_exception,
            retryable=True # 네트워크 이슈일 확률이 높으므로 기본 재시도
        )

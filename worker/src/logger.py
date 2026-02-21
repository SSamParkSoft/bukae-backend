import logging
import os
import json
import datetime
import traceback
from typing import Any, Dict

class JSONFormatter(logging.Formatter):
    """
    [JSON 구조화 로거 포매터]
    로그 레코드를 사람이 읽기 쉬운 텍스트가 아닌, 기계가 파싱하기 쉬운 JSON 포맷으로 변환합니다.
    ELK Stack, CloudWatch 등 로그 수집 시스템에서의 검색 및 필터링 효율성을 극대화합니다.
    """
    def format(self, record: logging.LogRecord) -> str:
        log_record: Dict[str, Any] = {
            "timestamp": datetime.datetime.utcnow().isoformat() + "Z",
            "level": record.levelname,
            "message": record.getMessage(),
            "module": record.module,
            "line": record.lineno,
            "func": record.funcName,
        }

        # TaskAdapter를 통해 주입된 작업 ID (Context Tracking)
        if hasattr(record, "job_id"):
            log_record["job_id"] = record.job_id
        
        # 예외 정보가 있는 경우 상세 스택 트레이스 포함
        if record.exc_info:
            log_record["exception"] = self.formatException(record.exc_info)
            log_record["stack_trace"] = traceback.format_exception(*record.exc_info)

        # extra={} 키워드로 전달된 추가 필드 병합
        if hasattr(record, "original_extra"):
             log_record.update(record.original_extra)

        return json.dumps(log_record, ensure_ascii=False)

class TaskAdapter(logging.LoggerAdapter):
    """
    [작업 컨텍스트 어댑터]
    모든 로그 메시지에 'job_id'를 자동으로 주입하여, 
    멀티스레드/비동기 환경에서도 특정 작업의 로그 트래킹을 보장합니다.
    """
    def __init__(self, logger: logging.Logger, job_id: str):
        super().__init__(logger, {"job_id": job_id})

    def process(self, msg: str, kwargs: Any) -> tuple:
        # kwargs 내에 'extra' 딕셔너리가 없다면 생성합니다.
        kwargs.setdefault("extra", {})
        # JSONFormatter가 record.job_id를 꺼내볼 수 있도록 주입해줍니다.
        kwargs["extra"].update(self.extra)
        return msg, kwargs

def get_logger(name: str, job_id: str = None) -> logging.Logger:
    """
    [로거 팩토리]
    JSONFormatter가 적용된 로거 인스턴스를 반환합니다.
    job_id가 제공되면 TaskAdapter로 래핑하여 반환합니다.
    """
    logger = logging.getLogger(name)
    
    # 중복 핸들러 추가 방지
    if not logger.handlers:
        handler = logging.StreamHandler()
        formatter = JSONFormatter()
        handler.setFormatter(formatter)
        logger.addHandler(handler)
        
        # [Log Level] 환경변수 제어 (Default: INFO)
        # 개발 중(DEBUG)과 운영(INFO) 간 유연한 전환 지원
        log_level_str = os.getenv("LOG_LEVEL", "INFO").upper()
        logger.setLevel(getattr(logging, log_level_str, logging.INFO))
    
    # 상위 로거로 전파를 차단하여 중복 로깅 방지
    logger.propagate = False

    if job_id:
        return TaskAdapter(logger, job_id)
    return logger

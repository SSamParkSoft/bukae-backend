package com.java.bukae.exception;

import lombok.Getter;

/**
 * [비즈니스 로직 예외]
 * <p>
 * 비즈니스 로직 수행 중 의도적으로 발생시키는 커스텀 예외입니다.
 * </p>
 */
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    /**
     * ErrorCode에 정의된 기본 메시지를 사용합니다.
     */
    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    /**
     * ErrorCode의 기본 메시지 대신, 상세 메시지를 직접 지정합니다.
     * (로그에는 상세 메시지가 남고, ErrorCode 정보도 유지됩니다.)
     */
    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
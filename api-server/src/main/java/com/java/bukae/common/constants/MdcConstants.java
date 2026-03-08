package com.java.bukae.common.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * [MDC 상수 정의]
 * <p>
 * 로그 컨텍스트(MDC)에서 사용되는 키 값들을 중앙 관리합니다.
 * </p>
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MdcConstants {

    /**
     * 추적 ID (Trace ID) 키
     * - HTTP Header: X-Request-ID
     * - Log Config: %X{traceId}
     */
    public static final String TRACE_ID = "traceId";

    /**
     * 사용자 이메일 키
     * - Log Config: %X{userEmail}
     */
    public static final String USER_EMAIL = "userEmail";
}

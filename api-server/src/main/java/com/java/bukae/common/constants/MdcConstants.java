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

    /**
     * 사용자 UUID 키
     * - Log Config: MDC JSON field userId
     */
    public static final String USER_ID = "userId";

    /**
     * 프로젝트 UUID 키
     * - Log Config: MDC JSON field projectId
     */
    public static final String PROJECT_ID = "projectId";

    /**
     * Temporal workflow id 키
     * - Log Config: MDC JSON field workflowId
     */
    public static final String WORKFLOW_ID = "workflowId";

    /**
     * Temporal run id 키
     * - Log Config: MDC JSON field runId
     */
    public static final String RUN_ID = "runId";

    /**
     * 도메인 작업명 키
     * - 예: submitBenchmark, handle_generation_request, recordProjectFailure
     */
    public static final String OPERATION = "operation";

    /**
     * 실패 분류 키
     * - 예: timeout, benchmark_source_auth_required
     */
    public static final String FAILURE_CATEGORY = "failureCategory";
}

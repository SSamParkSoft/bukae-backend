package com.java.bukae.exception;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * [에러 코드 정의]
 * <p>
 * 애플리케이션 전역에서 사용되는 에러 코드를 정의한 Enum 입니다.
 * </p>
 *
 * <h3>코드 네이밍 규칙:</h3>
 * <ul>
 * <li><b>C (Common):</b> 공통 에러 (C001 ~)</li>
 * <li><b>A (Auth):</b> 인증/인가 관련 (A001 ~)</li>
 * <li><b>U (User):</b> 사용자 관련 (U001 ~)</li>
 * <li><b>V (Video/Job):</b> 비즈니스 도메인 관련 (V001 ~)</li>
 * </ul>
 */
@Getter
@AllArgsConstructor
public enum ErrorCode {

    // =========================================================================
    // Common (공통)
    // =========================================================================
    INVALID_INPUT_VALUE(HttpStatus.BAD_REQUEST, "C001", "입력값이 올바르지 않습니다."),
    INVALID_TYPE_VALUE(HttpStatus.BAD_REQUEST, "C002", "요청 타입이 올바르지 않습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "C003", "지원하지 않는 HTTP 메서드입니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "C004", "요청한 리소스를 찾을 수 없습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "C005", "해당 정보를 찾을 수 없습니다."),

    // 500 계열
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "C500", "서버 내부 오류가 발생했습니다. (Unhandled Exception)"),
    EXTERNAL_API_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "C501", "외부 API 호출 중 오류가 발생했습니다."),
    SERVER_CONFIG_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "C502", "서버 설정 오류가 발생했습니다."),

    // [추가됨] 시스템 논리 오류 (DB 데이터 불일치 등)
    SYSTEM_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "C503", "치명적인 시스템 오류가 발생했습니다."),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "C504", "요청 횟수가 너무 많습니다. 잠시 후 다시 시도해주세요."),
    EXTERNAL_API_LIMIT_EXCEEDED(HttpStatus.SERVICE_UNAVAILABLE, "C505", "외부 API 요청 한도를 초과했습니다. 잠시 후 다시 시도해주세요."),
    AUTH_STATE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_STATE_UNAVAILABLE", "계정 접근 확인이 지연되고 있습니다. 잠시 후 다시 시도해 주세요."),
    PUBLIC_ADMISSION_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "PUBLIC_ADMISSION_BUSY", "요청 접수 확인이 지연되고 있습니다. 잠시 후 다시 확인해 주세요."),

    HISTORY_MUTATION_EMPTY(HttpStatus.BAD_REQUEST, "HISTORY_MUTATION_EMPTY", "history mutation 항목이 필요합니다."),
    HISTORY_ITEM_TYPE_INVALID(HttpStatus.BAD_REQUEST, "HISTORY_ITEM_TYPE_INVALID", "history itemType이 올바르지 않습니다."),
    HISTORY_ITEM_ID_INVALID(HttpStatus.BAD_REQUEST, "HISTORY_ITEM_ID_INVALID", "history itemId가 올바르지 않습니다."),
    HISTORY_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "HISTORY_ITEM_NOT_FOUND", "history 항목을 찾을 수 없습니다."),
    HISTORY_TITLE_INVALID(HttpStatus.BAD_REQUEST, "HISTORY_TITLE_INVALID", "history title은 1~200자여야 합니다."),
    HISTORY_VISIBILITY_INVALID(HttpStatus.BAD_REQUEST, "HISTORY_VISIBILITY_INVALID", "history visibility가 올바르지 않습니다."),
    HISTORY_BATCH_LIMIT_EXCEEDED(HttpStatus.BAD_REQUEST, "HISTORY_BATCH_LIMIT_EXCEEDED", "history batch 항목은 1~20개여야 합니다."),
    HISTORY_IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "HISTORY_IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key가 필요합니다."),
    HISTORY_IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT, "HISTORY_IDEMPOTENCY_KEY_REUSED", "동일한 Idempotency-Key가 다른 요청에 사용되었습니다."),
    COMMON_SELECTION_EMPTY(HttpStatus.BAD_REQUEST, "COMMON_SELECTION_EMPTY", "Common 선택 항목이 필요합니다."),
    COMMON_SELECTION_CARDINALITY(HttpStatus.BAD_REQUEST, "COMMON_SELECTION_CARDINALITY", "Common 선택 항목 수가 올바르지 않습니다."),
    COMMON_SELECTION_DUPLICATE(HttpStatus.BAD_REQUEST, "COMMON_SELECTION_DUPLICATE", "Common 선택 항목이 중복되었습니다."),
    COMMON_SELECTION_NOT_COMPLETED(HttpStatus.BAD_REQUEST, "COMMON_SELECTION_NOT_COMPLETED", "Common 선택 항목이 완료되지 않았습니다."),
    COMMON_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_ITEM_NOT_FOUND", "Common 선택 항목을 찾을 수 없습니다."),
    COMMON_ITEM_NOT_OWNED(HttpStatus.NOT_FOUND, "COMMON_ITEM_NOT_OWNED", "Common 선택 항목을 찾을 수 없습니다."),
    COMMON_LINEAGE_CYCLE(HttpStatus.BAD_REQUEST, "COMMON_LINEAGE_CYCLE", "Common lineage cycle이 감지되었습니다."),
    COMMON_LINEAGE_DEPTH_EXCEEDED(HttpStatus.BAD_REQUEST, "COMMON_LINEAGE_DEPTH_EXCEEDED", "Common lineage depth가 제한을 초과했습니다."),
    COMMON_LEAF_UNAVAILABLE(HttpStatus.BAD_REQUEST, "COMMON_LEAF_UNAVAILABLE", "Common leaf를 사용할 수 없습니다."),
    COMMON_IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "COMMON_IDEMPOTENCY_KEY_REQUIRED", "Common Idempotency-Key가 필요합니다."),
    COMMON_IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT, "COMMON_IDEMPOTENCY_KEY_REUSED", "Common Idempotency-Key가 재사용되었습니다."),
    COMMON_INTERNAL(HttpStatus.INTERNAL_SERVER_ERROR, "COMMON_INTERNAL", "Common 분석을 처리할 수 없습니다."),
    REFERENCE_IDEATION_SELECTION_INVALID(HttpStatus.BAD_REQUEST, "REFERENCE_IDEATION_SELECTION_INVALID", "Reference ideation 선택 항목이 올바르지 않습니다."),
    REFERENCE_IDEATION_IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "REFERENCE_IDEATION_IDEMPOTENCY_KEY_REQUIRED", "Reference ideation Idempotency-Key가 필요합니다."),
    REFERENCE_IDEATION_IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT, "REFERENCE_IDEATION_IDEMPOTENCY_KEY_REUSED", "Reference ideation Idempotency-Key가 재사용되었습니다."),
    REFERENCE_IDEATION_NOT_FOUND(HttpStatus.NOT_FOUND, "REFERENCE_IDEATION_NOT_FOUND", "Reference ideation을 찾을 수 없습니다."),
    REFERENCE_IDEATION_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "REFERENCE_IDEATION_UNAVAILABLE", "Reference ideation을 지금 시작할 수 없습니다."),
    REFERENCE_IDEATION_INTERNAL(HttpStatus.INTERNAL_SERVER_ERROR, "REFERENCE_IDEATION_INTERNAL", "Reference ideation을 처리할 수 없습니다."),
    REFERENCE_IDEATION_RESULT_UNAVAILABLE(HttpStatus.CONFLICT, "REFERENCE_IDEATION_RESULT_UNAVAILABLE", "Reference ideation 결과를 사용할 수 없습니다."),
    REFERENCE_ANALYSIS_VERSION_UNSUPPORTED(HttpStatus.CONFLICT, "REFERENCE_ANALYSIS_VERSION_UNSUPPORTED", "Reference analysis V2를 사용할 수 없습니다."),
    REFERENCE_ANALYSIS_IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT, "REFERENCE_ANALYSIS_IDEMPOTENCY_KEY_REUSED", "동일한 분석 요청 키가 다른 요청에 사용되었습니다."),

    // =========================================================================
    // Auth & Security (인증/권한)
    // =========================================================================
    LOGIN_REQUIRED(HttpStatus.UNAUTHORIZED, "A001", "로그인이 필요한 서비스입니다."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "A002", "Refresh Token이 유효하지 않거나 만료되었습니다."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "A003", "접근 권한이 없습니다."),
    INVALID_REDIRECT_URI(HttpStatus.BAD_REQUEST, "A004", "허용되지 않은 리다이렉트 URI 입니다."),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "A005", "토큰이 만료되었습니다. 다시 로그인해주세요."),
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "A006", "아이디 또는 비밀번호가 올바르지 않습니다."),
    PROJECT_EXECUTION_RETIRED(HttpStatus.GONE, "PROJECT_EXECUTION_RETIRED", "기존 프로젝트 실행 기능이 종료되었습니다."),
    PROJECT_EXPIRED(HttpStatus.GONE, "PROJECT_EXPIRED", "보관기간이 만료되어 삭제된 프로젝트입니다."),

    // =========================================================================
    // User (사용자)
    // =========================================================================
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "U001", "존재하지 않는 사용자입니다."),
    EMAIL_DUPLICATION(HttpStatus.CONFLICT, "U002", "이미 사용 중인 이메일입니다."),

    BETA_TRIAL_EXHAUSTED(HttpStatus.PAYMENT_REQUIRED, "PLAN001", "영상 분석 체험 2회를 모두 이용했거나 분석이 진행 중입니다."),
    PRO_SUBSCRIPTION_REQUIRED(HttpStatus.FORBIDDEN, "PLAN002", "Pro 구독이 필요한 기능입니다."),
    PLAN_ACCESS_PENDING(HttpStatus.CONFLICT, "PLAN003", "결제 처리가 끝난 뒤 다시 이용해 주세요."),
    PLAN_OPERATION_CONFLICT(HttpStatus.CONFLICT, "PLAN004", "이용 요청의 상태가 일치하지 않습니다."),
    PRO_GIFT_REQUEST_ID_REUSED(HttpStatus.CONFLICT, "PRO_GIFT_REQUEST_ID_REUSED", "이미 다른 지급 요청에 사용된 requestId입니다."),
    PRO_GIFT_BILLING_IN_PROGRESS(HttpStatus.CONFLICT, "PRO_GIFT_BILLING_IN_PROGRESS", "결제, 갱신 또는 환불 상태를 확인한 뒤 다시 시도해 주세요."),

    // =========================================================================
    // Payment (결제)
    // =========================================================================
    PAYMENT_PURCHASE_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "P005", "구독 결제가 비활성화되어 있습니다."),
    PAYMENT_STATE_CONFLICT(HttpStatus.CONFLICT, "P007", "결제 상태가 요청과 일치하지 않습니다."),
    SUBSCRIPTION_REFUND_NOT_ALLOWED(HttpStatus.CONFLICT, "P009", "이미 이용했거나 환불 신청 기한이 지난 결제는 환불할 수 없습니다."),
    SUBSCRIPTION_REFUND_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "P010", "구독 현금 환불 기능이 비활성화되어 있습니다."),

    // =========================================================================
    // Domain: Video & Job (도메인 비즈니스)
    // =========================================================================
    VIDEO_NOT_FOUND(HttpStatus.NOT_FOUND, "V001", "해당 비디오를 찾을 수 없습니다."),
    JOB_NOT_FOUND(HttpStatus.NOT_FOUND, "V002", "작업 정보를 찾을 수 없습니다."),
    // AI Title Generation 관련 (추가)
    AI_GENERATION_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "V100", "AI 제목 생성 중 오류가 발생했습니다."),
    AI_RESPONSE_EMPTY(HttpStatus.INTERNAL_SERVER_ERROR, "V101", "AI가 유효한 제목을 생성하지 못했습니다."),
    AI_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "V102", "AI 응답 시간이 초과되었습니다."),
    AI_INAPPROPRIATE_CONTENT(HttpStatus.BAD_REQUEST, "V103", "입력 내용에 부적절한 표현이 포함되어 제목을 생성할 수 없습니다."),

    // [Gemini]
    GEMINI_SAFETY_BLOCK(HttpStatus.BAD_REQUEST, "V104", "안전 설정에 의해 콘텐츠 생성이 차단되었습니다."),
    GEMINI_PARSING_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "V105", "AI 응답 데이터 파싱에 실패했습니다.");

    private final HttpStatus status;
    private final String code; // 프론트엔드 식별용 고유 코드
    private final String message;
}

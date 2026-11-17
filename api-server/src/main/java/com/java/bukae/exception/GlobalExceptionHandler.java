package com.java.bukae.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.java.bukae.common.security.SensitiveValueSanitizer;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.NonNull;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.ContentCachingRequestWrapper;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.project.admission.PublicAdmissionBusyException;

/**
 * [전역 예외 처리 핸들러]
 * <p>
 * 애플리케이션 전역(Controller 레벨)에서 발생하는 예외를 감지하여,
 * 클라이언트에게 표준화된 JSON 응답({@link ErrorResponse})을 반환합니다.
 * </p>
 *
 * <h3>운영 및 로그 정책:</h3>
 * <ul>
 * <li><b>TraceId:</b> 모든 에러 응답에 TraceId를 포함시켜, 클라이언트 문의 시 로그 추적이 가능하도록
 * 합니다.</li>
 * <li><b>WARN Level:</b> 클라이언트 과실(400 Bad Request) 및 예상 가능한 비즈니스 예외는 WARN 로그로
 * 남깁니다.</li>
 * <li><b>ERROR Level:</b> 서버 로직 오류(NullPointer 등) 및 시스템 장애(500)는 ERROR 로그로 남겨
 * 즉각적인 알람 대상이 되게 합니다.</li>
 * </ul>
 */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {

        private final SlackWebhookService slackWebhookService;
        private static final int SLACK_PAYLOAD_SNIPPET_LIMIT = 1500;

        @Value("${app.alert.business-4xx.enabled:false}")
        private boolean business4xxAlertEnabled;

        @Value("${app.alert.include-request-payload:false}")
        private boolean includeRequestPayloadInSlackAlert;

        @ExceptionHandler(com.java.bukae.security.authstate.AuthStateUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleAuthStateUnavailable(
            com.java.bukae.security.authstate.AuthStateUnavailableException exception, HttpServletRequest request) {
        ErrorCode code = ErrorCode.AUTH_STATE_UNAVAILABLE;
        return ResponseEntity.status(code.getStatus()).header("Retry-After", "1").body(ErrorResponse.builder()
                .timestamp(LocalDateTime.now()).status(code.getStatus().value()).code(code.getCode())
                .error(code.getStatus().getReasonPhrase()).message(code.getMessage())
                .path(request.getRequestURI()).build());
    }

    @ExceptionHandler(PublicAdmissionBusyException.class)
        public ResponseEntity<ErrorResponse> handlePublicAdmissionBusy(
                        PublicAdmissionBusyException ex, HttpServletRequest request) {
                log.warn("[접수 대기] TraceId: {}, URL: {}", getTraceId(), request.getRequestURI());
                ErrorCode code = ErrorCode.PUBLIC_ADMISSION_BUSY;
                ResponseEntity<ErrorResponse> response = createErrorResponseEntity(
                                code.getStatus(), code.getCode(), code.getMessage(), request);
                return ResponseEntity.status(response.getStatusCode())
                                .header("Retry-After", "1")
                                .body(response.getBody());
        }

        /**
         * [Custom Business Exception]
         * 개발자가 의도적으로 발생시킨 비즈니스 예외 처리 (예: 중복 이메일, 잔액 부족 등)
         */
        @ExceptionHandler(BusinessException.class)
        public ResponseEntity<ErrorResponse> handleBusinessException(BusinessException ex, HttpServletRequest request) {
                ErrorCode errorCode = ex.getErrorCode();
                log.warn("[비즈니스 예외] TraceId: {}, URL: {}, 코드: {}, 메시지: {}", getTraceId(),
                                request.getRequestURI(), errorCode.getCode(), ex.getMessage());
                sendBusinessExceptionSlackAlertIfNeeded(ex, request);
                return createErrorResponseEntity(Objects.requireNonNull(errorCode.getStatus()), errorCode.getCode(),
                                errorCode.getMessage(),
                                request);
        }

        /**
         * [Validation Error - @Valid DTO]
         * API 요청 바디(@RequestBody)의 유효성 검사 실패 (JSON 필드 검증 실패)
         */
        @ExceptionHandler(MethodArgumentNotValidException.class)
        public ResponseEntity<ErrorResponse> handleMethodArgumentNotValidException(MethodArgumentNotValidException ex,
                        HttpServletRequest request) {
                log.warn("[유효성 검사 실패] TraceId: {}, URL: {}, 메시지: {}", getTraceId(), request.getRequestURI(),
                                ex.getMessage());
                return createValidationResponseEntity(ex.getBindingResult(), request);
        }

        /**
         * [Validation Error - @ModelAttribute]
         * 폼 데이터 전송 또는 Query Parameter 바인딩 실패
         */
        @ExceptionHandler(BindException.class)
        public ResponseEntity<ErrorResponse> handleBindException(BindException ex, HttpServletRequest request) {
                log.warn("[파라미터 바인딩 실패] TraceId: {}, URL: {}, 메시지: {}", getTraceId(), request.getRequestURI(),
                                ex.getMessage());
                return createValidationResponseEntity(ex.getBindingResult(), request);
        }

        /**
         * [Validation Error - @RequestParam / @PathVariable]
         * 컨트롤러 파라미터 레벨의 유효성 검사 실패 시 발생 (예: @Min(1) Long id)
         * -> 이 예외 처리가 없으면 500 에러로 나가는 경우가 많음
         */
        @ExceptionHandler(ConstraintViolationException.class)
        public ResponseEntity<ErrorResponse> handleConstraintViolationException(ConstraintViolationException ex,
                        HttpServletRequest request) {
                log.warn("[파라미터 제약조건 위반] TraceId: {}, URL: {}, 메시지: {}", getTraceId(), request.getRequestURI(),
                                ex.getMessage());
                return createErrorResponseEntity(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_INPUT_VALUE.getCode(),
                                "요청 파라미터 값이 유효하지 않습니다.", request);
        }

        /**
         * [400 Bad Request - Type Mismatch]
         * 파라미터 타입 불일치 (예: Long 필드에 "abc" 문자열 입력)
         */
        @ExceptionHandler(MethodArgumentTypeMismatchException.class)
        public ResponseEntity<ErrorResponse> handleMethodArgumentTypeMismatchException(
                        MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
                log.warn("[파라미터 타입 불일치] TraceId: {}, URL: {}, 필드명: {}, 입력값: {}", getTraceId(), request.getRequestURI(),
                                ex.getName(), ex.getValue());
                return createErrorResponseEntity(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_TYPE_VALUE.getCode(),
                                "요청 파라미터의 타입이 올바르지 않습니다.", request);
        }

        @ExceptionHandler(MissingRequestHeaderException.class)
        public ResponseEntity<ErrorResponse> handleMissingRequestHeaderException(
                        MissingRequestHeaderException ex, HttpServletRequest request) {
                ErrorCode errorCode = "Idempotency-Key".equalsIgnoreCase(ex.getHeaderName())
                                ? ErrorCode.COMMON_IDEMPOTENCY_KEY_REQUIRED
                                : ErrorCode.INVALID_INPUT_VALUE;
                return createErrorResponseEntity(errorCode.getStatus(), errorCode.getCode(),
                                errorCode.getMessage(), request);
        }

        /**
         * [400 Bad Request - JSON Parse Error]
         * JSON 문법 오류 또는 지원하지 않는 포맷 요청 시 발생
         */
        @ExceptionHandler(HttpMessageNotReadableException.class)
        public ResponseEntity<ErrorResponse> handleHttpMessageNotReadableException(HttpMessageNotReadableException ex,
                        HttpServletRequest request) {
                log.warn("[JSON 파싱 실패] TraceId: {}, URL: {}, 메시지: {}", getTraceId(), request.getRequestURI(),
                                ex.getMessage());
                return createErrorResponseEntity(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_INPUT_VALUE.getCode(),
                                "요청 본문(Body)을 읽을 수 없습니다. JSON 형식을 확인해주세요.", request);
        }

        /**
         * [404 Not Found - Spring Boot 3.2+]
         * 존재하지 않는 URL 요청 시 발생 (정적 리소스 포함)
         */
        @ExceptionHandler(NoResourceFoundException.class)
        public ResponseEntity<ErrorResponse> handleNoResourceFoundException(NoResourceFoundException ex,
                        HttpServletRequest request) {
                log.warn("[페이지 없음-404] TraceId: {}, URL: {}, 원인: {}", getTraceId(), request.getRequestURI(),
                                ex.getMessage());
                return createErrorResponseEntity(HttpStatus.NOT_FOUND, "G404", "요청하신 리소스(URL)를 찾을 수 없습니다.", request);
        }

        /**
         * [405 Method Not Allowed]
         * 잘못된 HTTP 메서드 요청 (예: GET 엔드포인트에 POST 요청)
         */
        @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
        public ResponseEntity<ErrorResponse> handleHttpRequestMethodNotSupportedException(
                        HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
                log.warn("[지원하지 않는 메서드] TraceId: {}, URL: {}, 시도한 메서드: {}", getTraceId(), request.getRequestURI(),
                                ex.getMethod());
                return createErrorResponseEntity(HttpStatus.METHOD_NOT_ALLOWED, ErrorCode.METHOD_NOT_ALLOWED.getCode(),
                                "지원하지 않는 HTTP 메서드입니다.", request);
        }

        /**
         * [403 Forbidden - Access Denied]
         * 인가(Authorization) 처리 실패 - Spring Security 예외
         */
        @ExceptionHandler(AccessDeniedException.class)
        public ResponseEntity<ErrorResponse> handleAccessDeniedException(AccessDeniedException ex,
                        HttpServletRequest request) {
                log.warn("[접근 권한 거부] TraceId: {}, URL: {}, 메시지: {}", getTraceId(), request.getRequestURI(),
                                ex.getMessage());
                return createErrorResponseEntity(HttpStatus.FORBIDDEN, ErrorCode.ACCESS_DENIED.getCode(),
                                "접근 권한이 없습니다.",
                                request);
        }

        /**
         * [500 Internal Server Error]
         * 정의되지 않은 모든 예외를 처리하는 최후의 보루 (Fail-Safe)
         * -> 스택 트레이스를 로그에 남겨 장애 원인을 추적해야 함
         */
        @ExceptionHandler(Exception.class)
        public ResponseEntity<ErrorResponse> handleException(Exception ex, HttpServletRequest request) {
                // ERROR 레벨 로그에는 예외 객체(ex)를 함께 넘겨야 스택 트레이스가 남습니다.
                log.error("[서버 내부 오류] TraceId: {}, URL: {}, 원인: {}", getTraceId(), request.getRequestURI(),
                                ex.getMessage(),
                                ex);

                try {
                        Map<String, String> context = Map.of(
                                        "TraceId", getTraceId(),
                                        "Request URI", request.getRequestURI(),
                                        "Method", request.getMethod(),
                                        "Client IP", request.getRemoteAddr());

                        slackWebhookService.sendCriticalAlert(
                                        "서버 내부 치명적 오류 (500)",
                                        safeValue(ex.getMessage(), ex.getClass().getSimpleName()),
                                        context);
                } catch (Exception slackEx) {
                        log.error("Failed to send Slack alert", slackEx);
                }

                return createErrorResponseEntity(HttpStatus.INTERNAL_SERVER_ERROR,
                                ErrorCode.INTERNAL_SERVER_ERROR.getCode(),
                                "서버 내부 오류가 발생했습니다. 관리자에게 문의하세요.", request);
        }

        // =================================================================================
        // Helper Methods
        // =================================================================================

        private void sendBusinessExceptionSlackAlertIfNeeded(BusinessException ex, HttpServletRequest request) {
                ErrorCode errorCode = ex.getErrorCode();
                HttpStatus status = errorCode.getStatus();
                if (!status.is5xxServerError() && !business4xxAlertEnabled) {
                        return;
                }
                try {
                        Map<String, String> context = businessExceptionSlackContext(ex, request);
                        String message = safeValue(ex.getMessage(), errorCode.getMessage());
                        if (status.is5xxServerError()) {
                                slackWebhookService.sendCriticalAlert("서버성 비즈니스 예외 발생", message, context);
                        } else {
                                slackWebhookService.sendWarningAlert("비즈니스 예외 발생", message, context);
                        }
                } catch (Exception slackEx) {
                        log.error("Failed to send Slack alert for business exception", slackEx);
                }
        }

        private Map<String, String> businessExceptionSlackContext(BusinessException ex, HttpServletRequest request) {
                ErrorCode errorCode = ex.getErrorCode();
                Map<String, String> context = new LinkedHashMap<>();
                context.put("TraceId", getTraceId());
                context.put("User", safeValue(MDC.get(MdcConstants.USER_EMAIL), "ANONYMOUS"));
                context.put("API", buildRequestLine(request));
                context.put("Status", String.valueOf(errorCode.getStatus().value()));
                context.put("Error Code", errorCode.getCode());
                context.put("Client IP", safeValue(request.getRemoteAddr(), "unknown"));
                context.put("Why", safeValue(ex.getMessage(), errorCode.getMessage()));
                context.put("Request Payload", requestPayloadSnippet(request));
                return context;
        }

        private String buildRequestLine(HttpServletRequest request) {
                return request.getMethod() + " "
                                + SensitiveValueSanitizer.sanitizeRequestTarget(request.getRequestURI(),
                                                request.getQueryString());
        }

        private String requestPayloadSnippet(HttpServletRequest request) {
                if (!includeRequestPayloadInSlackAlert) {
                        return "(disabled)";
                }
                if (!(request instanceof ContentCachingRequestWrapper wrapper)) {
                        return "(request body unavailable)";
                }
                byte[] content = wrapper.getContentAsByteArray();
                if (content.length == 0) {
                        return "(empty)";
                }
                Charset charset = safeCharset(wrapper.getCharacterEncoding());
                String rawPayload = new String(content, charset);
                return SensitiveValueSanitizer.sanitizeRequestPayload(rawPayload, SLACK_PAYLOAD_SNIPPET_LIMIT);
        }

        private Charset safeCharset(String encoding) {
                if (encoding == null || encoding.isBlank()) {
                        return StandardCharsets.UTF_8;
                }
                try {
                        return Charset.forName(encoding);
                } catch (Exception ignored) {
                        return StandardCharsets.UTF_8;
                }
        }

        private String safeValue(String value, String fallback) {
                return value == null || value.isBlank() ? fallback : value;
        }

        private ResponseEntity<ErrorResponse> createErrorResponseEntity(@NonNull HttpStatus status, String code,
                        String message,
                        HttpServletRequest request) {
                return ResponseEntity.status(status)
                                .body(ErrorResponse.builder()
                                                .timestamp(LocalDateTime.now())
                                                .status(status.value())
                                                .code(code)
                                                .error(status.getReasonPhrase())
                                                .message(message)
                                                .path(request.getRequestURI())
                                                .traceId(getTraceId())
                                                .build());
        }

        private ResponseEntity<ErrorResponse> createValidationResponseEntity(BindingResult bindingResult,
                        HttpServletRequest request) {
                Map<String, String> errors = new HashMap<>();

                bindingResult.getAllErrors().forEach(error -> {
                        String fieldName = (error instanceof FieldError) ? ((FieldError) error).getField()
                                        : error.getObjectName();
                        String errorMessage = error.getDefaultMessage();
                        errors.put(fieldName, errorMessage);
                });

                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                                .body(ErrorResponse.builder()
                                                .timestamp(LocalDateTime.now())
                                                .status(HttpStatus.BAD_REQUEST.value())
                                                .code(ErrorCode.INVALID_INPUT_VALUE.getCode())
                                                .error("Validation Failed")
                                                .message("입력값 유효성 검사에 실패했습니다.")
                                                .path(request.getRequestURI())
                                                .traceId(getTraceId())
                                                .validationErrors(errors)
                                                .build());
        }

        /**
         * MDC 에서 TraceId 조회
         * (없을 경우 임시 ID 생성하여 추적 끊김 방지)
         */
        private String getTraceId() {
                String traceId = MDC.get(MdcConstants.TRACE_ID);
                if (traceId == null) {
                        traceId = "GEN-" + UUID.randomUUID().toString().substring(0, 8);
                        log.debug("MDC 에 TraceId가 없어 임시 ID를 생성했습니다: {}", traceId);
                }
                return traceId;
        }
}

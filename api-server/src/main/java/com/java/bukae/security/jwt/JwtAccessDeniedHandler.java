package com.java.bukae.security.jwt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;

/**
 * 인증된 사용자(Authenticated)가 필요한 권한(Role) 없이 리소스에 접근할 때 호출되는 핸들러.
 * <p>
 * <b>역할:</b>
 * <ul>
 * <li>Spring Security의 인가(Authorization) 실패 시 동작합니다. (예: 일반 User가 Admin 페이지 접근 시도)</li>
 * <li><b>403 Forbidden</b> 상태 코드와 함께 JSON 포맷의 에러 응답을 반환합니다.</li>
 * </ul>
 * </p>
 * <p>
 * <b>비교:</b>
 * <ul>
 * <li>{@link JwtAuthenticationEntryPoint}: 로그인 자체가 안 된 경우 (401)</li>
 * <li>{@link JwtAccessDeniedHandler}: 로그인 했으나 권한이 없는 경우 (403)</li>
 * </ul>
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAccessDeniedHandler implements AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    /**
     * 인가(Authorization) 예외 발생 시 처리 로직.
     *
     * @param request               HttpServletRequest
     * @param response              HttpServletResponse
     * @param accessDeniedException 발생한 접근 거부 예외
     * @throws IOException 입출력 예외
     */
    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException {

        // [보안 감사 로그] 누가, 어디에 접근하려 했는지 기록
        // 403 에러는 인증된 사용자가 원인이므로, Principal 정보를 함께 남기는 것이 중요합니다.
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String userEmail = (auth != null) ? auth.getName() : "Unknown";

        log.warn("[Access Denied] 접근 권한 부족 (403) - User: {}, URI: {}, Message: {}",
                userEmail, request.getRequestURI(), accessDeniedException.getMessage());

        // 1. 공통 에러 코드 활용 (ACCESS_DENIED: 403 Forbidden)
        ErrorCode errorCode = ErrorCode.ACCESS_DENIED;

        response.setStatus(errorCode.getStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        // 2. 표준 에러 응답 객체 생성
        ErrorResponse errorResponse = ErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(errorCode.getStatus().value())
                .error(errorCode.getStatus().getReasonPhrase()) // "Forbidden"
                .message("접근 권한이 없습니다. 관리자에게 문의하세요.") // 사용자 친화적 메시지 권장
                .path(request.getRequestURI())
                .build();

        // 3. JSON 응답 출력
        response.getWriter().write(objectMapper.writeValueAsString(errorResponse));
    }
}
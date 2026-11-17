package com.java.bukae.security.jwt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * Converts Resource Server authentication failures into the API error envelope.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationEntryPoint implements AuthenticationEntryPoint {

        private final ObjectMapper objectMapper;

        // 무시할 정적 리소스 패턴 목록 (로그 오염 방지)
        private static final String[] IGNORED_STATIC_RESOURCES = {
                        "/",
                        "/index.html",
                        "/favicon.ico",
                        "/robots.txt",
                        "/sitemap.xml"
        };

        /**
         * 인증 예외 발생 시 클라이언트에게 보낼 응답을 생성합니다.
         *
         * @param request       HttpServletRequest
         * @param response      HttpServletResponse
         * @param authException 발생한 인증 예외 (원인 파악용)
         * @throws IOException 입출력 예외
         */
        @Override
        public void commence(
                        HttpServletRequest request,
                        HttpServletResponse response,
                        AuthenticationException authException) throws IOException {

                String requestUri = request.getRequestURI();

                // 0. 정적 리소스나 봇이 자주 찾는 파일에 대한 인증 실패는 로그 레벨을 낮추고 404 처리
                // API 서버 특성상 해당 리소스는 존재하지 않거나 제공하지 않으므로 404가 적절
                if (isIgnoredTarget(requestUri)) {
                        log.debug("[Authentication] 정적 리소스 접근 차단 - URI: {}", requestUri);
                        response.sendError(HttpServletResponse.SC_NOT_FOUND);
                        return;
                }

                log.warn("[Authentication Error] 인증 실패 - URI: {}, Message: {}",
                                requestUri, authException.getMessage());

                ErrorCode errorCode;

                if (findCause(authException, com.java.bukae.security.authstate.AuthStateUnavailableException.class) != null) {
                        errorCode = ErrorCode.AUTH_STATE_UNAVAILABLE;
                        response.setHeader("Retry-After", "1");
                } else if (isExpiredBearer(authException)) {
                        errorCode = ErrorCode.TOKEN_EXPIRED;
                } else if (authException instanceof InvalidBearerTokenException) {
                        errorCode = ErrorCode.LOGIN_REQUIRED;
                } else {
                        errorCode = ErrorCode.LOGIN_REQUIRED;
                }

                response.setStatus(errorCode.getStatus().value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding("UTF-8");

                ErrorResponse errorResponse = ErrorResponse.builder()
                                .timestamp(LocalDateTime.now())
                                .status(errorCode.getStatus().value())
                                .code(errorCode.getCode())
                                .error(errorCode.getStatus().getReasonPhrase()) // "Unauthorized"
                                .message(errorCode.getMessage())
                                .path(requestUri)
                                .build();

                String jsonResponse = objectMapper.writeValueAsString(errorResponse);
                response.getWriter().write(jsonResponse);
        }

        private boolean isExpiredBearer(AuthenticationException authException) {
                JwtValidationException jwtValidationException = findCause(authException, JwtValidationException.class);
                if (jwtValidationException != null) {
                        return jwtValidationException.getErrors().stream().anyMatch(this::isExpiredValidationError);
                }
                return containsExpiredKeyword(authException.getMessage())
                                || containsExpiredKeyword(rootCauseMessage(authException));
        }

        private boolean isIgnoredTarget(String uri) {
                for (String ignored : IGNORED_STATIC_RESOURCES) {
                        if (uri.equals(ignored)) {
                                return true;
                        }
                        if (!"/".equals(ignored) && ignored.endsWith("/") && uri.startsWith(ignored)) {
                                return true;
                        }
                }
                return false;
        }

        private boolean isExpiredValidationError(OAuth2Error error) {
                if (error == null || error.getDescription() == null) {
                        return false;
                }
                String normalizedDescription = error.getDescription().toLowerCase(Locale.ROOT);
                return normalizedDescription.startsWith("jwt expired at")
                                || normalizedDescription.contains("token expired");
        }

        private String rootCauseMessage(Throwable throwable) {
                Throwable current = throwable;
                while (current != null && current.getCause() != null && current.getCause() != current) {
                        current = current.getCause();
                }
                return current == null ? null : current.getMessage();
        }

        private boolean containsExpiredKeyword(String message) {
                return message != null && message.toLowerCase(Locale.ROOT).contains("expired");
        }

        private <T extends Throwable> T findCause(Throwable throwable, Class<T> targetType) {
                Throwable current = throwable;
                while (current != null) {
                        if (targetType.isInstance(current)) {
                                return targetType.cast(current);
                        }
                        Throwable next = current.getCause();
                        if (next == current) {
                                break;
                        }
                        current = next;
                }
                return null;
        }
}

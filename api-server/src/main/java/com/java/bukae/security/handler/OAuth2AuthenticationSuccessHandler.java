package com.java.bukae.security.handler;

import com.java.bukae.common.constants.MdcConstants;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.OAuthRedirectValidator;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.security.util.CookieUtils;
import com.java.bukae.user.service.auth.RefreshSessionService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.util.Objects;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository.REDIRECT_URI_PARAM_COOKIE_NAME;

/**
 * OAuth2 인증 성공 후의 후처리(Post-Processing)를 담당하는 핸들러.
 * <p>
 * <b>주요 역할:</b>
 * <ol>
 * <li><b>보안 검증 (Security):</b> Open Redirect 취약점을 막기 위해 허용된 URI 로만 리다이렉트 되는지
 * 검사합니다.</li>
 * <li><b>토큰 발급 (Issuance):</b> Refresh Token(HttpOnly Cookie)을 생성하고 저장합니다.</li>
 * <li><b>예외 처리 (Error Handling):</b> 필터 레벨에서 발생하는 예외를 잡아 표준 API 응답
 * 포맷(ErrorResponse)으로 반환합니다.</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2AuthenticationSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private static final String REFRESH_TOKEN_COOKIE_NAME = "refresh_token";

    private final JwtTokenProvider jwtTokenProvider;
    private final HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
    private final RefreshSessionService refreshSessionService;
    private final ObjectMapper objectMapper; // JSON 응답 변환용
    private final OAuthRedirectValidator redirectValidator;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.java.bukae.security.mcp.McpBrowserFlowService mcpBrowserFlows;

    @org.springframework.beans.factory.annotation.Value("${app.oauth2.access-token-query-enabled:false}")
    private boolean accessTokenQueryEnabled;

    /**
     * 인증 성공 시 호출되는 메인 메서드.
     * <p>
     * <b>주의:</b> 이 메서드는 Spring Security Filter Chain 내부에서 동작하므로,
     * 여기서 발생한 예외는 @RestControllerAdvice(GlobalExceptionHandler)까지 도달하지 못합니다.
     * 따라서 try-catch 블록을 통해 예외를 포착하고 직접 에러 응답(JSON)을 작성해야 합니다.
     */
    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) throws IOException {
        try {
            String targetUrl = determineTargetUrl(request, response, authentication);

            if (response.isCommitted()) {
                log.debug("[OAuth2] 응답이 이미 커밋되어 리다이렉트할 수 없습니다. Target: {}", targetUrl);
                return;
            }

            // 인증 과정에서 사용된 임시 쿠키(state 등) 정리
            clearAuthenticationAttributes(request, response);

            // 프론트엔드로 리다이렉트한다. Access Token은 기본적으로 URL에 노출하지 않는다.
            getRedirectStrategy().sendRedirect(request, response, targetUrl);

        } catch (BusinessException e) {
            // [예외 처리] 비즈니스 로직(유효하지 않은 URI 등) 위반 시 표준 에러 응답 반환
            sendErrorResponse(response, e);
        } catch (org.springframework.web.server.ResponseStatusException e) {
            clearAuthenticationAttributes(request, response);
            response.sendError(e.getStatusCode().value(), e.getReason());
        } catch (Exception e) {
            // [예외 처리] 예상치 못한 시스템 오류
            log.error("[OAuth2] 핸들러 처리 중 예상치 못한 오류 발생", e);
            sendErrorResponse(response, new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR));
        }
    }

    @Override
    protected String determineTargetUrl(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) {
        Optional<String> redirectUri = CookieUtils.getCookie(request, REDIRECT_URI_PARAM_COOKIE_NAME)
                .map(Cookie::getValue);
        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        // Only a provider-state-bound MCP login can return to the fixed backend resume path.
        String targetUrl = mcpBrowserFlows != null && mcpBrowserFlows.isBoundGoogleCallback(request)
                ? mcpBrowserFlows.completeGoogleLogin(request, principal.getId())
                : redirectValidator.resolveAuthorizedRedirectUri(redirectUri);
        String resolvedTargetUrl = Objects.requireNonNull(targetUrl);

        if (accessTokenQueryEnabled && !(mcpBrowserFlows != null && mcpBrowserFlows.isBoundGoogleCallback(request))) {
            // Legacy compatibility only. Generate this before issuing refresh state so a failure cannot leak a session.
            String accessToken = jwtTokenProvider.generateAccessToken(authentication);
            resolvedTargetUrl = UriComponentsBuilder.fromUriString(resolvedTargetUrl)
                    .queryParam("accessToken", accessToken)
                    .build().toUriString();
        }

        RefreshSessionService.IssuedRefreshToken issuedRefreshToken = refreshSessionService.issueForLogin(principal.getId(), request);
        addRefreshTokenCookie(request, response, issuedRefreshToken.rawToken(), issuedRefreshToken.expiresInSeconds());

        log.info("[OAuth2-SUCCESS] 로그인 성공 및 DB 토큰 저장 완료 - User: {}", principal.getEmail());
        return resolvedTargetUrl;
    }

    /**
     * 인증 관련 임시 쿠키 삭제
     */
    protected void clearAuthenticationAttributes(HttpServletRequest request, HttpServletResponse response) {
        super.clearAuthenticationAttributes(request);
        httpCookieOAuth2AuthorizationRequestRepository.removeAuthorizationRequestCookies(request, response);
    }

    /**
     * Refresh Token 쿠키 설정 (HttpOnly, Secure)
     */
    private void addRefreshTokenCookie(
            HttpServletRequest request,
            HttpServletResponse response,
            String refreshToken,
            long expiresInSeconds) {
        // CookieUtils 내부에서 setHttpOnly(true)가 적용되어 있어야 함 (XSS 방지)
        CookieUtils.addCookie(request, response, REFRESH_TOKEN_COOKIE_NAME, refreshToken, expiresInSeconds);
    }

    /**
     * [Filter 레벨 예외 처리]
     * GlobalExceptionHandler와 동일한 형태의 JSON 에러 응답을 수동으로 생성하여 클라이언트에 전달합니다.
     */
    private void sendErrorResponse(HttpServletResponse response, BusinessException e) throws IOException {
        ErrorCode errorCode = e.getErrorCode();

        // 로그 기록 (보안/운영 모니터링용)
        log.warn("[OAuth2 인증실패] {} - {}", errorCode.name(), errorCode.getMessage());

        // HTTP 응답 헤더 설정
        response.setStatus(errorCode.getStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        // Trace ID 생성 (로그 추적용)
        String traceId = MDC.get(MdcConstants.TRACE_ID);
        if (traceId == null) {
            traceId = UUID.randomUUID().toString();
        }

        // ErrorResponse 객체 생성
        ErrorResponse errorResponse = ErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(errorCode.getStatus().value())
                .error(errorCode.getStatus().getReasonPhrase())
                .message(errorCode.getMessage())
                .path("/oauth2/authorization") // 필터 특성상 정확한 path 유추가 어려우므로 대표 경로 사용
                .traceId(traceId)
                .build();

        // JSON 변환 후 출력
        response.getWriter().write(objectMapper.writeValueAsString(errorResponse));
    }
}

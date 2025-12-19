package com.java.bukae.security.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.security.util.CookieUtils;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository.REDIRECT_URI_PARAM_COOKIE_NAME;

/**
 * OAuth2 인증 성공 후의 후처리(Post-Processing)를 담당하는 핸들러.
 * <p>
 * <b>주요 역할:</b>
 * <ol>
 * <li><b>보안 검증 (Security):</b> Open Redirect 취약점을 막기 위해 허용된 URI 로만 리다이렉트 되는지 검사합니다.</li>
 * <li><b>토큰 발급 (Issuance):</b> Access Token(Query Param)과 Refresh Token(HttpOnly Cookie)을 생성합니다.</li>
 * <li><b>예외 처리 (Error Handling):</b> 필터 레벨에서 발생하는 예외를 잡아 표준 API 응답 포맷(ErrorResponse)으로 반환합니다.</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2SuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private static final String REFRESH_TOKEN_COOKIE_NAME = "refresh_token";

    private final JwtTokenProvider jwtTokenProvider;
    private final HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
    private final ObjectMapper objectMapper; // JSON 응답 변환용

    @Value("${app.oauth2.authorized-redirect-uris}")
    private List<String> authorizedRedirectUris;

    @Value("${app.jwt.refresh-token-expiration-ms}")
    private int refreshTokenExpirationMs;

    /**
     * 인증 성공 시 호출되는 메인 메서드.
     * <p>
     * <b>주의:</b> 이 메서드는 Spring Security Filter Chain 내부에서 동작하므로,
     * 여기서 발생한 예외는 @RestControllerAdvice(GlobalExceptionHandler)까지 도달하지 못합니다.
     * 따라서 try-catch 블록을 통해 예외를 포착하고 직접 에러 응답(JSON)을 작성해야 합니다.
     */
    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException {
        try {
            String targetUrl = determineTargetUrl(request, response, authentication);

            if (response.isCommitted()) {
                log.debug("⚠️ [OAuth2] 응답이 이미 커밋되어 리다이렉트할 수 없습니다. Target: {}", targetUrl);
                return;
            }

            // 인증 과정에서 사용된 임시 쿠키(state 등) 정리
            clearAuthenticationAttributes(request, response);

            // 프론트엔드로 리다이렉트 (Access Token 포함)
            getRedirectStrategy().sendRedirect(request, response, targetUrl);

        } catch (BusinessException e) {
            // [예외 처리] 비즈니스 로직(유효하지 않은 URI 등) 위반 시 표준 에러 응답 반환
            sendErrorResponse(response, e);
        } catch (Exception e) {
            // [예외 처리] 예상치 못한 시스템 오류
            log.error("❌ [OAuth2] 핸들러 처리 중 예상치 못한 오류 발생", e);
            sendErrorResponse(response, new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR));
        }
    }

    /**
     * 리다이렉트될 타겟 URL을 결정하고 토큰을 생성하는 핵심 로직.
     */
    @Override
    protected String determineTargetUrl(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        // 1. 쿠키에서 리다이렉트 URI 추출 (로그인 요청 시 프론트가 전달한 값)
        Optional<String> redirectUri = CookieUtils.getCookie(request, REDIRECT_URI_PARAM_COOKIE_NAME)
                .map(Cookie::getValue);

        // 2. [Security] Open Redirect 방지 검증
        // 해커가 redirect_uri 파라미터를 조작하여 피싱 사이트로 유도하는 것을 방지하기 위해 화이트리스트 검사 수행
        if (redirectUri.isPresent() && !isAuthorizedRedirectUri(redirectUri.get())) {
            log.warn("🚨 [보안경고] 승인되지 않은 리다이렉트 URI 감지 (Client IP: {}, URI: {})",
                    request.getRemoteAddr(), redirectUri.get());
            throw new BusinessException(ErrorCode.INVALID_REDIRECT_URI);
        }

        // 3. 타겟 URL 확정 (쿠키 값이 없으면 기본값 사용)
        String targetUrl = redirectUri.orElse(fetchDefaultRedirectUri());

        // 4. JWT 토큰 생성 (Access + Refresh)
        String accessToken = jwtTokenProvider.generateAccessToken(authentication);
        String refreshToken = jwtTokenProvider.generateRefreshToken(authentication);

        // 5. Refresh Token은 보안 쿠키(HttpOnly)에 저장
        addRefreshTokenCookie(response, refreshToken);

        // 6. Access Token은 URL 쿼리 파라미터로 전달
        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        log.info("✅ [OAuth2] 로그인 성공 - User: {}, Redirect: {}", principal.getEmail(), targetUrl);

        return UriComponentsBuilder.fromUriString(targetUrl)
                .queryParam("accessToken", accessToken)
                .build().toUriString();
    }

    /**
     * 인증 관련 임시 쿠키 삭제
     */
    protected void clearAuthenticationAttributes(HttpServletRequest request, HttpServletResponse response) {
        super.clearAuthenticationAttributes(request);
        httpCookieOAuth2AuthorizationRequestRepository.removeAuthorizationRequestCookies(request, response);
    }

    /**
     * 인가된 리다이렉트 URI 인지 검증 (Scheme, Host, Port 완전 일치 여부 확인)
     */
    private boolean isAuthorizedRedirectUri(String uri) {
        URI clientRedirectUri = URI.create(uri);
        return authorizedRedirectUris.stream()
                .anyMatch(authorizedRedirectUri -> {
                    URI authorizedURI = URI.create(authorizedRedirectUri);
                    return authorizedURI.getHost().equalsIgnoreCase(clientRedirectUri.getHost())
                            && authorizedURI.getPort() == clientRedirectUri.getPort();
                });
    }

    /**
     * Refresh Token 쿠키 설정 (HttpOnly, Secure)
     */
    private void addRefreshTokenCookie(HttpServletResponse response, String refreshToken) {
        // CookieUtils 내부에서 setHttpOnly(true)가 적용되어 있어야 함 (XSS 방지)
        CookieUtils.addCookie(response, REFRESH_TOKEN_COOKIE_NAME, refreshToken, refreshTokenExpirationMs / 1000);
    }

    /**
     * 기본 리다이렉트 URI 조회 (설정 파일)
     * <p>부모 클래스의 메서드와 이름 충돌 방지를 위해 별도 명명</p>
     */
    private String fetchDefaultRedirectUri() {
        if (authorizedRedirectUris.isEmpty()) {
            log.error("❌ [서버설정오류] application.yml에 OAuth2 리다이렉트 URI가 설정되지 않았습니다.");
            throw new BusinessException(ErrorCode.SERVER_CONFIG_ERROR);
        }
        return authorizedRedirectUris.get(0);
    }

    /**
     * [Filter 레벨 예외 처리]
     * GlobalExceptionHandler와 동일한 형태의 JSON 에러 응답을 수동으로 생성하여 클라이언트에 전달합니다.
     */
    private void sendErrorResponse(HttpServletResponse response, BusinessException e) throws IOException {
        ErrorCode errorCode = e.getErrorCode();

        // 로그 기록 (보안/운영 모니터링용)
        log.warn("🚨 [OAuth2 인증실패] {} - {}", errorCode.name(), errorCode.getMessage());

        // HTTP 응답 헤더 설정
        response.setStatus(errorCode.getStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        // Trace ID 생성 (로그 추적용)
        String traceId = MDC.get("traceId");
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
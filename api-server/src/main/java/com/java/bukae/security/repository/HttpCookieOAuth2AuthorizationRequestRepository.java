package com.java.bukae.security.repository;

import com.java.bukae.security.util.CookieUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Stores OAuth2 authorization requests in a short-lived signed cookie for stateless login.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HttpCookieOAuth2AuthorizationRequestRepository
        implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    public static final String OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME = "oauth2_auth_request";
    public static final String REDIRECT_URI_PARAM_COOKIE_NAME = "redirect_uri";
    private static final int COOKIE_EXPIRE_SECONDS = 180; // 3분 (인증 프로세스는 짧은 시간 내에 완료되어야 함)

    private final OAuth2AuthorizationRequestCookieCodec authorizationRequestCookieCodec;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.java.bukae.security.mcp.McpBrowserFlowService mcpBrowserFlows;

    /**
     * 쿠키에서 OAuth2 인증 요청 정보를 로드합니다.
     * <p>
     * 인증 공급자(Provider)로부터 리다이렉트되어 돌아왔을 때, 검증을 위해 기존 요청 정보를 복원하는 역할을 합니다.
     * </p>
     */
    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        return CookieUtils.getCookie(request, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME)
                .map(cookie -> decodeOrNull(cookie.getValue(), request))
                .orElse(null);
    }

    /**
     * OAuth2 인증 요청 정보를 쿠키에 저장합니다.
     * <p>
     * OAuth2 Authorization Code Request 시점에 호출되며,
     * 프론트엔드에서 보내온 리다이렉트 URI 파라미터가 있다면 별도의 쿠키로 함께 저장합니다.
     * </p>
     */
    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest, HttpServletRequest request,
            HttpServletResponse response) {
        // authorizationRequest가 null 이면 쿠키를 삭제하고 종료 (초기화 로직)
        if (authorizationRequest == null) {
            removeAuthorizationRequestCookies(request, response);
            return;
        }

        if (mcpBrowserFlows != null) mcpBrowserFlows.bindGoogleAuthorization(request, authorizationRequest);

        // Store a signed JSON DTO, not Java native serialization.
        // Client-provided serialized objects must never be deserialized from cookies.
        CookieUtils.addCookie(request, response, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME,
                authorizationRequestCookieCodec.encode(authorizationRequest), COOKIE_EXPIRE_SECONDS);

        // 2. 로그인 성공 후 리다이렉트할 URI가 요청 파라미터에 있다면 쿠키에 임시 저장
        // (로그인 성공 핸들러에서 이 쿠키를 읽어 프론트엔드의 원래 페이지로 이동시킴)
        String redirectUriAfterLogin = request.getParameter(REDIRECT_URI_PARAM_COOKIE_NAME);
        if (StringUtils.hasText(redirectUriAfterLogin)) {
            CookieUtils.addCookie(request, response, REDIRECT_URI_PARAM_COOKIE_NAME, redirectUriAfterLogin,
                    COOKIE_EXPIRE_SECONDS);
        }
    }

    /**
     * 저장된 인증 요청 정보를 조회하고, 쿠키에서 제거합니다.
     * <p>
     * <b>중요:</b> Spring Security 5.x 이상 흐름에서는 `OAuth2LoginAuthenticationFilter`가
     * 인증 시도를 할 때 이 메서드를 호출합니다. 정보를 가져옴과 동시에 사용된 쿠키(일회성)는 삭제해야 합니다.
     * </p>
     * * @return 삭제 전 조회된 Authorization Request 객체
     */
    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
            HttpServletResponse response) {
        OAuth2AuthorizationRequest authorizationRequest = this.loadAuthorizationRequest(request);
        if (mcpBrowserFlows != null) mcpBrowserFlows.markGoogleCallback(request, authorizationRequest);

        // 인증 프로세스가 진행되므로, 인증 요청 쿠키는 더 이상 필요하지 않아 삭제 처리
        CookieUtils.deleteCookie(request, response, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME);

        // 주의: REDIRECT_URI 쿠키는 여기서 지우지 않고 AuthenticationSuccessHandler 에서 사용 후 지웁니다.

        return authorizationRequest;
    }

    /**
     * 인증 관련 모든 쿠키를 강제로 삭제합니다.
     * <p>
     * 로그인 성공/실패 핸들러에서 최종적으로 쿠키를 정리할 때 사용합니다.
     * </p>
     */
    public void removeAuthorizationRequestCookies(HttpServletRequest request, HttpServletResponse response) {
        CookieUtils.deleteCookie(request, response, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME);
        CookieUtils.deleteCookie(request, response, REDIRECT_URI_PARAM_COOKIE_NAME);
    }

    private OAuth2AuthorizationRequest decodeOrNull(String cookieValue, HttpServletRequest request) {
        try {
            return authorizationRequestCookieCodec.decode(cookieValue);
        } catch (IllegalArgumentException exception) {
            log.warn("OAuth2 authorization request cookie rejected: uri={} reason={}",
                    request.getRequestURI(), exception.getMessage());
            return null;
        }
    }
}

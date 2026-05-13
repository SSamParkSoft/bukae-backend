package com.java.bukae.security.repository;

import com.java.bukae.security.util.CookieUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * [쿠키 기반 OAuth2 인증 요청 저장소]
 * <p>
 * OIDC/OAuth2 인증 과정 중 인증 요청 정보(Authorization Request)를 세션이 아닌 <b>쿠키</b>에 저장하고
 * 검색합니다.
 * </p>
 * <p>
 * <b>역할 및 필요성:</b>
 * <ul>
 * <li>Spring Security OAuth2의 기본 구현은 `HttpSession`을 사용하여
 * `OAuth2AuthorizationRequest`를 저장합니다.</li>
 * <li>하지만 JWT 기반의 Stateless 아키텍처(REST API)에서는 세션을 유지하지 않으므로, 세션 대신 <b>쿠키</b>를
 * 저장소로 사용해야 합니다.</li>
 * <li>인증 요청 시 생성된 state, nonce, redirect_uri 등의 정보를 쿠키에 암호화/직렬화하여 저장했다가,
 * 인증 제공자(구글, 카카오 등)로부터 콜백이 오면 쿠키에서 해당 정보를 복원하여 검증합니다.</li>
 * </ul>
 * </p>
 */
@Component
@RequiredArgsConstructor
public class HttpCookieOAuth2AuthorizationRequestRepository
        implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    public static final String OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME = "oauth2_auth_request";
    public static final String REDIRECT_URI_PARAM_COOKIE_NAME = "redirect_uri";
    private static final int COOKIE_EXPIRE_SECONDS = 180; // 3분 (인증 프로세스는 짧은 시간 내에 완료되어야 함)

    private final OAuth2AuthorizationRequestCookieCodec authorizationRequestCookieCodec;

    /**
     * 쿠키에서 OAuth2 인증 요청 정보를 로드합니다.
     * <p>
     * 인증 공급자(Provider)로부터 리다이렉트되어 돌아왔을 때, 검증을 위해 기존 요청 정보를 복원하는 역할을 합니다.
     * </p>
     */
    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        return CookieUtils.getCookie(request, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME)
                .map(cookie -> authorizationRequestCookieCodec.decode(cookie.getValue()))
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
}

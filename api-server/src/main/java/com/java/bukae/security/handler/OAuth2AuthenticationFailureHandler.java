package com.java.bukae.security.handler;

import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.security.oauth.OAuthRedirectValidator;
import com.java.bukae.security.util.CookieUtils;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.util.Objects;

import static com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository.REDIRECT_URI_PARAM_COOKIE_NAME;

/**
 * [OAuth2 인증 실패 핸들러]
 * <p>
 * 소셜 로그인(Google, Kakao 등) 프로세스 중 예외가 발생했을 때 제어권을 넘겨받는 핸들러입니다.
 * (예: 사용자의 로그인 취소, 이미 가입된 이메일, 공급자 측 서버 에러 등)
 * </p>
 *
 * <h3>실무 구현 핵심 포인트:</h3>
 * <ul>
 * <li><b>UX (User Experience):</b> 에러 페이지(Whitelabel Error)를 보여주는 대신,
 * 프론트엔드 URL로 리다이렉트하여 "로그인이 취소되었습니다" 같은 알림(Toast/Alert)을 띄우도록 유도합니다.</li>
 * <li><b>State Cleanup:</b> 인증 실패 시에도 기존에 생성된 인증 요청 쿠키(JSESSIONID,
 * oauth2_auth_request)를
 * 반드시 삭제해야 다음 로그인 시도가 'Invalid State' 에러 없이 정상적으로 진행됩니다.</li>
 * <li><b>Security (Open Redirect 방어):</b> 리다이렉트 URI가 없거나 변조된 경우,
 * 외부 악성 사이트로 이동하는 것을 막기 위해 기본값(/)으로 강제 이동시킵니다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2AuthenticationFailureHandler extends SimpleUrlAuthenticationFailureHandler {

        // 쿠키 생성/삭제 로직이 캡슐화된 저장소 (Authorization Request Repository)
        private final HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
        private final OAuthRedirectValidator redirectValidator;

        @org.springframework.beans.factory.annotation.Autowired(required = false)
        private com.java.bukae.security.mcp.McpBrowserFlowService mcpBrowserFlows;

        /**
         * 인증 실패 시 호출되는 메인 메서드
         *
         * @param request   HTTP 요청 객체
         * @param response  HTTP 응답 객체
         * @param exception 발생한 인증 예외 (AuthenticationException)
         * @throws IOException 입출력 예외 처리
         */
        @Override
        public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                        AuthenticationException exception) throws IOException {

                if (mcpBrowserFlows != null && mcpBrowserFlows.isBoundGoogleCallback(request)) {
                        String target = mcpBrowserFlows.failGoogleLogin(request);
                        httpCookieOAuth2AuthorizationRequestRepository.removeAuthorizationRequestCookies(request, response);
                        getRedirectStrategy().sendRedirect(request, response, target);
                        return;
                }

                // =================================================================================
                // 1. Target URL 결정 (Failover Strategy)
                // =================================================================================
                // 프론트엔드에서 로그인 요청 시 'redirect_uri' 파라미터로 보낸 주소를 쿠키에서 꺼냅니다.
                // 쿠키가 없거나 허용되지 않은 값이면 서버 allowlist의 기본 URI로 대체합니다.
                String targetUrl = redirectValidator.resolveAuthorizedRedirectUriOrDefault(
                                CookieUtils.getCookie(request, REDIRECT_URI_PARAM_COOKIE_NAME)
                                                .map(Cookie::getValue));

                // =================================================================================
                // 2. 에러 전파 (Error Propagation)
                // =================================================================================
                // 프론트엔드 라우터가 에러 상황을 인지하고 UI에 표시할 수 있도록
                // URL 쿼리 파라미터에 에러 내용을 포함시킵니다.
                // 결과 URL 예시: http://localhost:3000/login?error=access_denied&exception=User
                // cancelled
                targetUrl = UriComponentsBuilder.fromUriString(Objects.requireNonNull(targetUrl))
                                .queryParam("error", exception.getLocalizedMessage())
                                .build().toUriString();

                // =================================================================================
                // 3. 인증 쿠키 정리 (Critical Step for Stateless Architecture)
                // =================================================================================
                // 인증 프로세스가 '실패'로 종료되었으므로, 과정 중에 생성된 임시 쿠키(State, Nonce 등)를 삭제합니다.
                // 이 단계가 누락되면, 사용자가 다시 로그인을 시도할 때 구(Old) 쿠키와 충돌하여 인증이 계속 실패할 수 있습니다.
                httpCookieOAuth2AuthorizationRequestRepository.removeAuthorizationRequestCookies(request, response);

                // =================================================================================
                // 4. 보안 감사 로그 (Security Audit Log)
                // =================================================================================
                // 실패 원인과 요청자 IP를 로깅하여 추후 보안 이슈 발생 시 트래킹 할 수 있도록 합니다.
                log.warn("[OAuth2 인증 실패] IP: {}, 원인: {}, 리다이렉트: {}",
                                request.getRemoteAddr(), exception.getMessage(), targetUrl);

                // =================================================================================
                // 5. 리다이렉트 수행
                // =================================================================================
                getRedirectStrategy().sendRedirect(request, response, targetUrl);
        }
}

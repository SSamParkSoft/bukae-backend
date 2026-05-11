package com.java.bukae.security.handler;

import com.java.bukae.security.oauth.OAuthRedirectValidator;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;

import java.util.List;

import static com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository.REDIRECT_URI_PARAM_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class OAuth2AuthenticationFailureHandlerTest {

    private final HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository =
            mock(HttpCookieOAuth2AuthorizationRequestRepository.class);
    private final OAuthRedirectValidator redirectValidator = new OAuthRedirectValidator(List.of(
            "https://bukae.co.kr/oauth/redirect",
            "http://localhost:3000/oauth/redirect"
    ));
    private final OAuth2AuthenticationFailureHandler handler =
            new OAuth2AuthenticationFailureHandler(authorizationRequestRepository, redirectValidator);

    @Test
    @DisplayName("인증 실패 시 허용된 redirect URI로만 이동한다")
    void onAuthenticationFailure_shouldRedirectToAuthorizedUri() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "http://localhost:3000/oauth/redirect"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationFailure(request, response, new BadCredentialsException("login_failed"));

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getHeader(HttpHeaders.LOCATION))
                .startsWith("http://localhost:3000/oauth/redirect")
                .contains("error=login_failed");
        verify(authorizationRequestRepository).removeAuthorizationRequestCookies(request, response);
    }

    @Test
    @DisplayName("인증 실패 시 변조된 redirect URI는 기본 허용 URI로 대체한다")
    void onAuthenticationFailure_shouldFallbackWhenRedirectUriIsNotAuthorized() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "https://evil.com/callback"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationFailure(request, response, new BadCredentialsException("login_failed"));

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getHeader(HttpHeaders.LOCATION))
                .startsWith("https://bukae.co.kr/oauth/redirect")
                .contains("error=login_failed");
        verify(authorizationRequestRepository).removeAuthorizationRequestCookies(request, response);
    }
}

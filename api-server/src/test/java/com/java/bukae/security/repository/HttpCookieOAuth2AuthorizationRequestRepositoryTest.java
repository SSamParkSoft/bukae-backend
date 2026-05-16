package com.java.bukae.security.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class HttpCookieOAuth2AuthorizationRequestRepositoryTest {

    private final HttpCookieOAuth2AuthorizationRequestRepository repository =
            new HttpCookieOAuth2AuthorizationRequestRepository(
                    new OAuth2AuthorizationRequestCookieCodec(new ObjectMapper(), "cookie-signing-secret"));

    @Test
    void loadAuthorizationRequest_shouldReturnNullForTamperedCookie() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
        request.setCookies(new Cookie(
                HttpCookieOAuth2AuthorizationRequestRepository.OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME,
                "tampered.cookie"
        ));

        assertThat(repository.loadAuthorizationRequest(request)).isNull();
    }
}

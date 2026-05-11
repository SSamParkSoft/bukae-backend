package com.java.bukae.security.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class CookieUtilsTest {

    @AfterEach
    void tearDown() {
        CookieUtils.resetConfigurationForTest();
    }

    @Test
    @DisplayName("쿠키 생성 시 HttpOnly, Secure, SameSite=Lax 속성을 함께 설정한다")
    void addCookie_shouldApplySecurityAttributes() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-Proto", "https");
        MockHttpServletResponse response = new MockHttpServletResponse();

        CookieUtils.addCookie(request, response, "refresh_token", "token-value", 60);

        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("refresh_token=token-value");
        assertThat(setCookie).contains("Path=/");
        assertThat(setCookie).contains("Max-Age=60");
        assertThat(setCookie).contains("Secure");
        assertThat(setCookie).contains("HttpOnly");
        assertThat(setCookie).contains("SameSite=Lax");
    }

    @Test
    @DisplayName("쿠키 삭제 시에도 생성 시와 동일한 보안 속성을 설정한다")
    void deleteCookie_shouldApplySameSecurityAttributes() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-Proto", "https");
        MockHttpServletResponse response = new MockHttpServletResponse();

        CookieUtils.deleteCookie(request, response, "refresh_token");

        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("refresh_token=");
        assertThat(setCookie).contains("Path=/");
        assertThat(setCookie).contains("Max-Age=0");
        assertThat(setCookie).contains("Secure");
        assertThat(setCookie).contains("HttpOnly");
        assertThat(setCookie).contains("SameSite=Lax");
    }

    @Test
    @DisplayName("로컬 HTTP 요청에서는 Secure 쿠키를 강제하지 않는다")
    void addCookie_shouldNotForceSecureCookieOnLocalHttp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        CookieUtils.addCookie(request, response, "refresh_token", "token-value", 60);

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).doesNotContain("Secure");
    }

    @Test
    @DisplayName("SameSite=None 설정 시 Secure 쿠키를 강제한다")
    void addCookie_shouldForceSecureWhenSameSiteNone() {
        CookieUtils.configureForTest("None", false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        CookieUtils.addCookie(request, response, "refresh_token", "token-value", 60);

        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("SameSite=None");
        assertThat(setCookie).contains("Secure");
    }

    @Test
    @DisplayName("APP_COOKIE_SECURE 설정으로 로컬 HTTP에서도 Secure 쿠키를 강제할 수 있다")
    void addCookie_shouldRespectConfiguredSecureCookiePolicy() {
        CookieUtils.configureForTest("Lax", true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        CookieUtils.addCookie(request, response, "refresh_token", "token-value", 60);

        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("SameSite=Lax");
        assertThat(setCookie).contains("Secure");
    }
}

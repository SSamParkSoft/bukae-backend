package com.java.bukae.security.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.OAuthRedirectValidator;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository.REDIRECT_URI_PARAM_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class OAuth2AuthenticationSuccessHandlerTest {

    private final JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
    private final HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository =
            mock(HttpCookieOAuth2AuthorizationRequestRepository.class);
    private final RefreshSessionService refreshSessionService = mock(RefreshSessionService.class);
    private final OAuthRedirectValidator redirectValidator =
            new OAuthRedirectValidator(List.of("https://bukae.co.kr/oauth/redirect"));
    private final OAuth2AuthenticationSuccessHandler handler = new OAuth2AuthenticationSuccessHandler(
            jwtTokenProvider,
            authorizationRequestRepository,
            refreshSessionService,
            new ObjectMapper().findAndRegisterModules(),
            redirectValidator
    );

    @Test
    @DisplayName("로그인 성공 시 기본 흐름에서는 access token을 URL에 노출하지 않는다")
    void onAuthenticationSuccess_shouldNotExposeAccessTokenInRedirectUrlByDefault() throws Exception {
        UUID userId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(
                userId,
                "user@test.com",
                List.of()
        );
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "https://bukae.co.kr/oauth/redirect"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        given(refreshSessionService.issueForLogin(eq(userId), eq(request)))
                .willReturn(new RefreshSessionService.IssuedRefreshToken("refresh-token", 60L, 1L));

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getHeader(HttpHeaders.LOCATION))
                .isEqualTo("https://bukae.co.kr/oauth/redirect");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("refresh_token=refresh-token");
        verify(refreshSessionService).issueForLogin(userId, request);
        verify(authorizationRequestRepository).removeAuthorizationRequestCookies(request, response);
        verify(jwtTokenProvider, never()).generateAccessToken(authentication);
    }

    @Test
    @DisplayName("레거시 플래그가 켜진 경우에만 access token query를 붙인다")
    void onAuthenticationSuccess_shouldAppendAccessTokenOnlyWhenLegacyFlagEnabled() throws Exception {
        ReflectionTestUtils.setField(handler, "accessTokenQueryEnabled", true);
        UUID userId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(
                userId,
                "user@test.com",
                List.of()
        );
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        given(jwtTokenProvider.generateAccessToken(authentication)).willReturn("access-token");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "https://bukae.co.kr/oauth/redirect"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        given(refreshSessionService.issueForLogin(eq(userId), eq(request)))
                .willReturn(new RefreshSessionService.IssuedRefreshToken("refresh-token", 60L, 1L));

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getHeader(HttpHeaders.LOCATION))
                .isEqualTo("https://bukae.co.kr/oauth/redirect?accessToken=access-token");
    }

    @Test
    @DisplayName("query와 fragment가 있는 허용 redirect URI도 기본 흐름에서는 그대로 유지한다")
    void onAuthenticationSuccess_shouldPreserveAuthorizedRedirectUriWithQueryAndFragment() throws Exception {
        OAuth2AuthenticationSuccessHandler queryHandler = new OAuth2AuthenticationSuccessHandler(
                jwtTokenProvider,
                authorizationRequestRepository,
                refreshSessionService,
                new ObjectMapper().findAndRegisterModules(),
                new OAuthRedirectValidator(List.of("https://bukae.co.kr/oauth/redirect?source=google#done"))
        );
        UUID userId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(
                userId,
                "user@test.com",
                List.of()
        );
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(
                REDIRECT_URI_PARAM_COOKIE_NAME,
                "https://bukae.co.kr/oauth/redirect?source=google#done"
        ));
        MockHttpServletResponse response = new MockHttpServletResponse();
        given(refreshSessionService.issueForLogin(eq(userId), eq(request)))
                .willReturn(new RefreshSessionService.IssuedRefreshToken("refresh-token", 60L, 1L));

        queryHandler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getHeader(HttpHeaders.LOCATION))
                .isEqualTo("https://bukae.co.kr/oauth/redirect?source=google#done");
        verify(jwtTokenProvider, never()).generateAccessToken(authentication);
    }

    @Test
    @DisplayName("레거시 플래그가 켜져도 access token query는 fragment 앞에 붙인다")
    void onAuthenticationSuccess_shouldAppendLegacyAccessTokenBeforeFragment() throws Exception {
        OAuth2AuthenticationSuccessHandler queryHandler = new OAuth2AuthenticationSuccessHandler(
                jwtTokenProvider,
                authorizationRequestRepository,
                refreshSessionService,
                new ObjectMapper().findAndRegisterModules(),
                new OAuthRedirectValidator(List.of("https://bukae.co.kr/oauth/redirect?source=google#done"))
        );
        ReflectionTestUtils.setField(queryHandler, "accessTokenQueryEnabled", true);
        UUID userId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(
                userId,
                "user@test.com",
                List.of()
        );
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        given(jwtTokenProvider.generateAccessToken(authentication)).willReturn("access-token");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(
                REDIRECT_URI_PARAM_COOKIE_NAME,
                "https://bukae.co.kr/oauth/redirect?source=google#done"
        ));
        MockHttpServletResponse response = new MockHttpServletResponse();
        given(refreshSessionService.issueForLogin(eq(userId), eq(request)))
                .willReturn(new RefreshSessionService.IssuedRefreshToken("refresh-token", 60L, 1L));

        queryHandler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getHeader(HttpHeaders.LOCATION))
                .isEqualTo("https://bukae.co.kr/oauth/redirect?source=google&accessToken=access-token#done");
    }

    @Test
    @DisplayName("레거시 access token query 생성 실패 시 refresh session과 cookie를 발급하지 않는다")
    void onAuthenticationSuccess_shouldNotIssueRefreshSessionWhenLegacyAccessTokenGenerationFails() throws Exception {
        ReflectionTestUtils.setField(handler, "accessTokenQueryEnabled", true);
        UUID userId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(
                userId,
                "user@test.com",
                List.of()
        );
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        given(jwtTokenProvider.generateAccessToken(authentication)).willThrow(new RuntimeException("signing failed"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "https://bukae.co.kr/oauth/redirect"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getStatus()).isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR.getStatus().value());
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
        verifyNoInteractions(refreshSessionService);
    }

    @Test
    @DisplayName("탈퇴 경합으로 로그인 세션 발급이 거절되면 기존 principal 토큰과 refresh cookie를 노출하지 않는다")
    void onAuthenticationSuccess_shouldNotExposeOldPrincipalWhenSessionIssueIsRejected() throws Exception {
        UUID userId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(
                userId,
                "withdrawn@test.com",
                List.of()
        );
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "https://bukae.co.kr/oauth/redirect"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        given(refreshSessionService.issueForLogin(eq(userId), eq(request)))
                .willThrow(new BusinessException(ErrorCode.ACCESS_DENIED));

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getStatus()).isEqualTo(ErrorCode.ACCESS_DENIED.getStatus().value());
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
        assertThat(response.getRedirectedUrl()).isNull();
        verify(jwtTokenProvider, never()).generateAccessToken(authentication);
    }

    @Test
    @DisplayName("로그인 성공 시 변조된 redirect URI는 토큰 발급 전에 차단한다")
    void onAuthenticationSuccess_shouldRejectUnauthorizedRedirectUriBeforeIssuingTokens() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "https://evil.com/callback"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationSuccess(request, response, mock(Authentication.class));

        assertThat(response.getStatus()).isEqualTo(ErrorCode.INVALID_REDIRECT_URI.getStatus().value());
        assertThat(response.getContentAsString()).contains(ErrorCode.INVALID_REDIRECT_URI.getMessage());
        verifyNoInteractions(jwtTokenProvider, refreshSessionService);
    }
}

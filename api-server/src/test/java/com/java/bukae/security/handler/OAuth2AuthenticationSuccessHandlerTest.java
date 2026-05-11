package com.java.bukae.security.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.OAuthRedirectValidator;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository.REDIRECT_URI_PARAM_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class OAuth2AuthenticationSuccessHandlerTest {

    private final JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
    private final HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository =
            mock(HttpCookieOAuth2AuthorizationRequestRepository.class);
    private final RefreshTokenRepository refreshTokenRepository = mock(RefreshTokenRepository.class);
    private final OAuthRedirectValidator redirectValidator =
            new OAuthRedirectValidator(List.of("https://bukae.co.kr/oauth/redirect"));
    private final OAuth2AuthenticationSuccessHandler handler = new OAuth2AuthenticationSuccessHandler(
            jwtTokenProvider,
            authorizationRequestRepository,
            refreshTokenRepository,
            new ObjectMapper().findAndRegisterModules(),
            redirectValidator
    );

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(handler, "refreshTokenExpirationMs", 60_000L);
    }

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
        given(jwtTokenProvider.generateRefreshToken(authentication)).willReturn("refresh-token");
        given(refreshTokenRepository.findByUserId(userId)).willReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "https://bukae.co.kr/oauth/redirect"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getHeader(HttpHeaders.LOCATION))
                .isEqualTo("https://bukae.co.kr/oauth/redirect");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("refresh_token=refresh-token");
        verify(refreshTokenRepository).save(any());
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
        given(jwtTokenProvider.generateRefreshToken(authentication)).willReturn("refresh-token");
        given(refreshTokenRepository.findByUserId(userId)).willReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(REDIRECT_URI_PARAM_COOKIE_NAME, "https://bukae.co.kr/oauth/redirect"));
        MockHttpServletResponse response = new MockHttpServletResponse();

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
                refreshTokenRepository,
                new ObjectMapper().findAndRegisterModules(),
                new OAuthRedirectValidator(List.of("https://bukae.co.kr/oauth/redirect?source=google#done"))
        );
        ReflectionTestUtils.setField(queryHandler, "refreshTokenExpirationMs", 60_000L);
        UUID userId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(
                userId,
                "user@test.com",
                List.of()
        );
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        given(jwtTokenProvider.generateRefreshToken(authentication)).willReturn("refresh-token");
        given(refreshTokenRepository.findByUserId(userId)).willReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(
                REDIRECT_URI_PARAM_COOKIE_NAME,
                "https://bukae.co.kr/oauth/redirect?source=google#done"
        ));
        MockHttpServletResponse response = new MockHttpServletResponse();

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
                refreshTokenRepository,
                new ObjectMapper().findAndRegisterModules(),
                new OAuthRedirectValidator(List.of("https://bukae.co.kr/oauth/redirect?source=google#done"))
        );
        ReflectionTestUtils.setField(queryHandler, "refreshTokenExpirationMs", 60_000L);
        ReflectionTestUtils.setField(queryHandler, "accessTokenQueryEnabled", true);
        UUID userId = UUID.randomUUID();
        var principal = com.java.bukae.security.principal.UserPrincipal.createFromToken(
                userId,
                "user@test.com",
                List.of()
        );
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        given(jwtTokenProvider.generateAccessToken(authentication)).willReturn("access-token");
        given(jwtTokenProvider.generateRefreshToken(authentication)).willReturn("refresh-token");
        given(refreshTokenRepository.findByUserId(userId)).willReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(
                REDIRECT_URI_PARAM_COOKIE_NAME,
                "https://bukae.co.kr/oauth/redirect?source=google#done"
        ));
        MockHttpServletResponse response = new MockHttpServletResponse();

        queryHandler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getHeader(HttpHeaders.LOCATION))
                .isEqualTo("https://bukae.co.kr/oauth/redirect?source=google&accessToken=access-token#done");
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
        verifyNoInteractions(jwtTokenProvider, refreshTokenRepository);
    }
}

package com.java.bukae.studio.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.coupang.CoupangProductResponse;
import com.java.bukae.studio.dto.request.AutoCreateScriptRequest;
import com.java.bukae.studio.dto.response.AutoCreateScriptResponse;
import com.java.bukae.studio.entity.ShortsScriptType;
import com.java.bukae.studio.service.ScriptService;
import io.github.bucket4j.Bucket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <h2>ScriptController 통합 테스트 (WebMvcTest)</h2>
 * <p>
 * AI 대본 생성 API의 동작을 검증합니다.
 * </p>
 * <b>검증 포인트:</b>
 * <ul>
 * <li>정상적인 요청 및 응답 (200 OK, JSON Array)</li>
 * <li>입력값 유효성 검사 (400 Bad Request, @Valid, Enum Binding)</li>
 * <li>Spring Security 및 Rate Limit 필터 의존성 해결</li>
 * </ul>
 */
@WebMvcTest(ScriptController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class ScriptControllerTest {

        @Autowired
        private MockMvc mockMvc;
        @Autowired
        private ObjectMapper objectMapper;

        @MockitoBean
        private ScriptService scriptService;

        // --- Security & Filter Dependency Mocks ---
        @MockitoBean
        private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
        @MockitoBean
        private JwtAccessDeniedHandler jwtAccessDeniedHandler;
        @MockitoBean
        private CustomOAuth2UserService customOAuth2UserService;
        @MockitoBean
        private OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
        @MockitoBean
        private OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
        @MockitoBean
        private HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
        @MockitoBean
        private JwtTokenProvider jwtTokenProvider;

        @MockitoBean
        private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;
        @MockitoBean
        private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
        @MockitoBean
        private RateLimitConfig rateLimitConfig;

        @BeforeEach
        void setUp() {
                // RateLimitFilter가 정상 동작하도록 Bucket Mocking
                Bucket mockBucket = Mockito.mock(Bucket.class);
                given(mockBucket.tryConsume(1)).willReturn(true);
                given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);
        }

        @Nested
        @DisplayName("Generate Script API")
        class GenerateScriptTest {

                @Test
                @DisplayName("generateScript_shouldReturn200_whenValidRequest: 유효한 파라미터로 요청 시 200 OK와 대본 리스트를 반환한다")
                void generateScript_shouldReturn200_whenValidRequest() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                        Collections.emptyList());

                        AutoCreateScriptRequest request = new AutoCreateScriptRequest();
                        ProductResponse mockProduct = CoupangProductResponse.builder()
                                        .productId("12345")
                                        .title("Delicious Tteokbokki")
                                        .salePrice(15000L).currency("KRW")
                                        .productUrl("https://coupang.com/item/123")
                                        .mallType("COUPANG").mallName("COUPANG")
                                        .build();

                        request.setProduct(mockProduct);
                        request.setType(ShortsScriptType.UNEXPECTED_TIP);
                        request.setImageUrls(List.of("https://img.com/1.jpg"));

                        AutoCreateScriptResponse mockResponse = AutoCreateScriptResponse.builder()
                                        .imageUrl("https://img.com/1.jpg")
                                        .script("Hello World")
                                        .build();

                        given(scriptService.generateAutoCreateScript(eq(userId), any(AutoCreateScriptRequest.class)))
                                        .willReturn(List.of(mockResponse));

                        // when & then
                        mockMvc.perform(post("/api/v1/studio/scripts/auto-create")
                                        .with(Objects.requireNonNull(
                                                        SecurityMockMvcRequestPostProcessors.authentication(
                                                                        new UsernamePasswordAuthenticationToken(
                                                                                        principal, null,
                                                                                        principal.getAuthorities()))))
                                        .with(Objects.requireNonNull(csrf()))
                                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                                        .content(Objects.requireNonNull(objectMapper.writeValueAsString(request))))
                                        .andDo(print())
                                        .andExpect(status().isOk())
                                        .andExpect(jsonPath("$").isArray())
                                        .andExpect(jsonPath("$[0].script").value("Hello World"));
                }

                @Test
                @DisplayName("generateScript_shouldReturn400_whenImageMissing: 필수 필드(이미지 URL) 누락 시 400 Bad Request를 반환한다")
                void generateScript_shouldReturn400_whenImageMissing() throws Exception {
                        // given
                        UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                        Collections.emptyList());

                        AutoCreateScriptRequest request = new AutoCreateScriptRequest();
                        ProductResponse mockProduct = CoupangProductResponse.builder().title("No Image").build();
                        request.setProduct(mockProduct);
                        request.setType(ShortsScriptType.UNEXPECTED_TIP);
                        request.setImageUrls(null); // @NotEmpty Violation

                        // when & then
                        mockMvc.perform(post("/api/v1/studio/scripts/auto-create")
                                        .with(Objects.requireNonNull(
                                                        SecurityMockMvcRequestPostProcessors.authentication(
                                                                        new UsernamePasswordAuthenticationToken(
                                                                                        principal, null,
                                                                                        principal.getAuthorities()))))
                                        .with(Objects.requireNonNull(csrf()))
                                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                                        .content(Objects.requireNonNull(objectMapper.writeValueAsString(request))))
                                        .andDo(print())
                                        .andExpect(status().isBadRequest());
                }

                @Test
                @DisplayName("generateScript_shouldReturn400_whenInvalidEnum: 존재하지 않는 타입(Enum) 요청 시 400 Bad Request를 반환한다")
                void generateScript_shouldReturn400_whenInvalidEnum() throws Exception {
                        // given
                        UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                        Collections.emptyList());

                        String invalidJsonBody = """
                                            {
                                                "product": {
                                                    "mallType": "COUPANG",
                                                    "title": "Test Product"
                                                },
                                                "type": "INVALID_TYPE",
                                                "imageUrls": ["https://test.com"]
                                            }
                                        """;

                        // when & then
                        mockMvc.perform(post("/api/v1/studio/scripts/auto-create")
                                        .with(Objects.requireNonNull(
                                                        SecurityMockMvcRequestPostProcessors.authentication(
                                                                        new UsernamePasswordAuthenticationToken(
                                                                                        principal, null,
                                                                                        principal.getAuthorities()))))
                                        .with(Objects.requireNonNull(csrf()))
                                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                                        .content(Objects.requireNonNull(invalidJsonBody)))
                                        .andDo(print())
                                        .andExpect(status().isBadRequest());
                }
        }
}

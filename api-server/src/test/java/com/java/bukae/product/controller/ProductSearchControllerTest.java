package com.java.bukae.product.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.config.WebConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.application.ProductSearchFacade;
import com.java.bukae.product.dto.coupang.CoupangProductResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import io.github.bucket4j.Bucket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <h2>ProductSearchController 통합 테스트 (WebMvcTest)</h2>
 * <p>
 * 상품 검색 API를 검증합니다.
 * Security 및 RateLimit 설정을 Mocking 하여 외부 의존성을 제거하고,
 * Facade 호출 및 예외 처리(ExceptionHandler) 동작을 확인합니다.
 * </p>
 */
@WebMvcTest(ProductSearchController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class, WebConfig.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class ProductSearchControllerTest {

        @Autowired
        private MockMvc mockMvc;
        @Autowired
        private ObjectMapper objectMapper;

        @MockitoBean
        private ProductSearchFacade productSearchFacade;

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
                // RateLimitFilter Bypass
                Bucket mockBucket = Mockito.mock(Bucket.class);
                given(mockBucket.tryConsume(1)).willReturn(true);
                given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);
        }

        @Nested
        @DisplayName("Product Search API")
        class SearchTest {

                @Test
                @DisplayName("search_shouldReturn200_whenValid: 정상적인 검색 요청 시 200 OK와 상품 리스트를 반환한다")
                void search_shouldReturn200_whenValid() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = UserPrincipal.createFromToken(userId, "test@test.com",
                                        Collections.emptyList());

                        ProductSearchRequest request = new ProductSearchRequest("iphone", MallType.COUPANG, null, 20);

                        ProductResponse response = CoupangProductResponse.builder()
                                        .productId("123")
                                        .title("아이폰 15")
                                        .salePrice(1000000L)
                                        .currency("KRW")
                                        .thumbnailUrl("https://img.com")
                                        .mallName("쿠팡")
                                        .mallType("COUPANG")
                                        .productUrl("https://link.com")
                                        .build();

                        given(productSearchFacade.search(any(), eq(userId))).willReturn(List.of(response));

                        // when & then
                        mockMvc.perform(post("/api/v1/products/search")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                                        .andDo(print())
                                        .andExpect(status().isOk())
                                        .andExpect(jsonPath("$[0].title").value("아이폰 15"))
                                        .andExpect(jsonPath("$[0].salePrice").value(1000000));
                }

                @Test
                @DisplayName("search_shouldReturn400_whenBusinessException: 비즈니스 예외 발생 시 400 에러 응답을 반환한다")
                void search_shouldReturn400_whenBusinessException() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = UserPrincipal.createFromToken(userId, "test@test.com",
                                        Collections.emptyList());

                        ProductSearchRequest request = new ProductSearchRequest("error", MallType.COUPANG, null, 20);

                        given(productSearchFacade.search(any(), eq(userId)))
                                        .willThrow(new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                                                        "Invalid Query"));

                        // when & then
                        mockMvc.perform(post("/api/v1/products/search")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                                        .andDo(print())
                                        .andExpect(status().isBadRequest())
                                        .andExpect(jsonPath("$.code").value("C001"))
                                        .andExpect(jsonPath("$.message").exists());

                        ArgumentCaptor<Map<String, String>> contextCaptor = ArgumentCaptor.forClass(Map.class);
                        verify(slackWebhookService).sendWarningAlert(
                                        eq("비즈니스 예외 발생"),
                                        eq("프론트에서 놓치기 쉬운 4xx 비즈니스 예외가 발생했습니다."),
                                        contextCaptor.capture());

                        Map<String, String> context = contextCaptor.getValue();
                        org.assertj.core.api.Assertions.assertThat(context.get("API"))
                                        .isEqualTo("POST /api/v1/products/search");
                        org.assertj.core.api.Assertions.assertThat(context.get("Status")).isEqualTo("400");
                        org.assertj.core.api.Assertions.assertThat(context.get("Error Code")).isEqualTo("C001");
                        org.assertj.core.api.Assertions.assertThat(context.get("Why")).isEqualTo("Invalid Query");
                        org.assertj.core.api.Assertions.assertThat(context.get("Request Payload")).contains("error");
                }
        }
}

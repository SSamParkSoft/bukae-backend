package com.java.bukae.product.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.application.ProductSearchFacade;
import com.java.bukae.product.dto.CoupangProductResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2SuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
 * [Zero-Env Controller Test - Strict Isolation]
 * 환경변수 없이 Controller + GlobalExceptionHandler 만 격리 테스트합니다.
 * SecurityConfig가 요구하는 모든 의존성을 Mock으로 대체하여 컨텍스트 로딩 실패를 방지합니다.
 */
@WebMvcTest(ProductSearchController.class)
// JwtAuthenticationFilter를 실제 Bean으로 등록하여 FilterChain이 정상 동작하도록 함 (MockBean X)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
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

        // --- [SecurityConfig Dependencies Check] ---
        @MockitoBean
        private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
        @MockitoBean
        private JwtAccessDeniedHandler jwtAccessDeniedHandler;
        @MockitoBean
        private CustomOAuth2UserService customOAuth2UserService;
        @MockitoBean
        private OAuth2SuccessHandler oAuth2SuccessHandler;
        @MockitoBean
        private OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
        @MockitoBean
        private HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;

        // JwtAuthenticationFilter가 사용하는 Bean은 Mock으로 주입
        @MockitoBean
        private JwtTokenProvider jwtTokenProvider;

        @Test
        @DisplayName("상품 검색 요청 시 정상적으로 200 OK 와 결과를 반환한다")
        void search_shouldReturn200_whenValidRequest() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                ProductSearchRequest request = new ProductSearchRequest("iphone", MallType.COUPANG, null, 20);

                ProductResponse response = CoupangProductResponse.builder()
                                .productId("123")
                                .title("아이폰 15")
                                .salePrice(1000000L)
                                .currency("KRW")
                                .thumbnailUrl("http://img.com")
                                .mallName("쿠팡")
                                .mallType("COUPANG")
                                .productUrl("http://link.com")
                                .build();

                given(productSearchFacade.search(any(), eq(userId))).willReturn(List.of(response));

                UserPrincipal principal = UserPrincipal.createFromToken(userId, "test@test.com",
                                Collections.emptyList());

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
        @DisplayName("[예외 검증] Facade에서 비즈니스 예외 발생 시 GlobalExceptionHandler가 400 JSON 반환")
        void search_shouldReturn400_whenBusinessException() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                ProductSearchRequest request = new ProductSearchRequest("error", MallType.COUPANG, null, 20);

                UserPrincipal principal = UserPrincipal.createFromToken(userId, "test@test.com",
                                Collections.emptyList());

                given(productSearchFacade.search(any(), eq(userId)))
                                .willThrow(new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "Invalid Query"));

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
        }
}

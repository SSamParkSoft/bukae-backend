package com.java.bukae.studio.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2SuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.studio.dto.ScriptRequest;
import com.java.bukae.studio.entity.ShortsScriptType;
import com.java.bukae.studio.service.ScriptService;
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
 * <h2>ScriptController 통합 테스트 (Zero-Env)</h2>
 * <p>
 * AI 대본 생성 기능을 검증합니다.<br>
 * DTO 필드 유효성 검사(@Valid)와 Enum 타입 바인딩 처리 여부를 중점적으로 확인합니다.
 * </p>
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

        // --- Security Mocks (환경변수 의존성 제거) ---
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
        @MockitoBean
        private JwtTokenProvider jwtTokenProvider;

        @Test
        @DisplayName("대본 생성(POST): 유효한 요청(Enum 포함) 시 200 OK와 결과를 반환한다")
        void generateScript_shouldReturn200() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                ScriptRequest request = new ScriptRequest();
                request.setTopic("Delicious Tteokbokki");
                request.setDescription("Spicy and Sweet");
                request.setType(ShortsScriptType.FOMO_ALERT); // Enum Binding Test
                request.setImageUrls(List.of("http://img.com/1.jpg"));

                given(scriptService.generateScript(eq(userId), any(ScriptRequest.class))).willReturn(List.of());

                // when & then
                mockMvc.perform(post("/api/v1/studio/scripts")
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities())))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andDo(print())
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$").isArray());
        }

        @Test
        @DisplayName("대본 생성(POST): 필수 필드(이미지URL) 누락 시 400 Bad Request를 반환한다")
        void generateScript_shouldReturn400_whenImageMissing() throws Exception {
                // given
                UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                Collections.emptyList());

                ScriptRequest request = new ScriptRequest();
                request.setTopic("No Image");
                request.setDescription("Desc");
                request.setType(ShortsScriptType.FOMO_ALERT);
                request.setImageUrls(null); // @NotEmpty Validation

                // when & then
                mockMvc.perform(post("/api/v1/studio/scripts")
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities())))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andDo(print())
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("대본 생성(POST): 존재하지 않는 타입(Enum) 요청 시 400 Bad Request를 반환한다 (JSON Parse Error)")
        void generateScript_shouldReturn400_whenInvalidEnumType() throws Exception {
                // given
                UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                Collections.emptyList());

                String invalidJsonBody = """
                                    {
                                        "topic": "Test",
                                        "description": "Desc",
                                        "type": "INVALID_TYPE",
                                        "imageUrls": ["http://test.com"]
                                    }
                                """;

                // when & then
                mockMvc.perform(post("/api/v1/studio/scripts")
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities())))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(invalidJsonBody))
                                .andDo(print())
                                .andExpect(status().isBadRequest()); // HttpMessageNotReadableException
        }
}

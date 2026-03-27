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
import com.java.bukae.studio.dto.request.AutoCreateJobRequest;
import com.java.bukae.studio.dto.request.StudioJobRequest;
import com.java.bukae.studio.dto.encoding.audio.AudioSettingsDto;
import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.config.RenderSettingsDto;
import com.java.bukae.studio.dto.encoding.config.ResolutionDto;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.dto.encoding.scene.SceneDto;
import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.service.StudioService;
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
 * [운영 관점의 테스트 설계 의도]
 * 1. API Contract 검증: 영상 처리 워커(Python/Celery)로 데이터를 넘기기 전, 데이터 규격의 무결성을 최전선에서
 * 보장함.
 * 2. 보안 컨텍스트 격리: JWT 필터 및 OAuth2 설정을 Mocking 하여 인증 절차의 오동작이 비즈니스 로직 테스트를 방해하지
 * 않도록 설계함.
 * 3. Rate Limit 방어: 트래픽 폭주 시나리오를 대비한 Bucket4j 설정을 테스트 환경에서도 명시적으로 제어함.
 */
@WebMvcTest(StudioController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class StudioControllerTest {

        @Autowired
        private MockMvc mockMvc;
        @Autowired
        private ObjectMapper objectMapper;

        @MockitoBean
        private StudioService studioService;

        // --- Security Infrastructure Mocks ---
        // 운영 환경의 복잡한 보안 필터 체인을 Mocking 하여 presentation 레이어 검증에만 집중함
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
        private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
        @MockitoBean
        private RateLimitConfig rateLimitConfig;

        @MockitoBean
        private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;

        @BeforeEach
        void setUp() {
                // [장애 대응] Rate Limiter에 의해 테스트가 차단되는 현상을 방지하기 위해 항상 가용 상태의 Bucket을 반환하도록 설정
                Bucket mockBucket = Mockito.mock(Bucket.class);
                given(mockBucket.tryConsume(1)).willReturn(true);
                given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);
        }

        @Nested
        @DisplayName("영상 작업 생성 API (POST /api/v1/studio/jobs)")
        class CreateJobTest {

                @Test
                @DisplayName("정상적인 작업 요청 시 202 Accepted를 반환하고 즉시 작업 ID를 제공해야 한다")
                void createStudioJob_shouldReturn202_whenValidParam() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = createUserPrincipal(userId);
                        AutoCreateJobRequest request = createAutoCreateJobRequest(JobType.AUTO_CREATE_VIDEO_FROM_DATA);

                        StudioJob mockJob = StudioJob.builder()
                                        .userId(userId)
                                        .status(StudioJobStatus.PENDING)
                                        .id(UUID.randomUUID())
                                        .build();

                        given(studioService.createStudioJob(eq(userId), any(StudioJobRequest.class)))
                                        .willReturn(mockJob);

                        // when & then
                        // [운영 지침] 영상 처리는 긴 시간이 소요되므로 200(OK) 대신 202(Accepted)를 반환하여 클라이언트의 타임아웃을 방지함
                        mockMvc.perform(post("/api/v1/studio/jobs")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                                        .andDo(print())
                                        .andExpect(status().isAccepted())
                                        .andExpect(jsonPath("$.jobId").exists())
                                        .andExpect(jsonPath("$.status").value("PENDING"));
                }

                @Test
                @DisplayName("상품 정보가 없는 인코딩 요청도 202 Accepted로 접수되어야 한다")
                void createStudioJob_shouldReturn202_whenMetadataMissing() throws Exception {
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = createUserPrincipal(userId);
                        AutoCreateJobRequest request = createAutoCreateJobRequest(JobType.AUTO_CREATE_VIDEO_FROM_DATA);
                        request.setEncodingRequest(request.getEncodingRequest().toBuilder().metadata(null).build());

                        StudioJob mockJob = StudioJob.builder()
                                        .userId(userId)
                                        .status(StudioJobStatus.PENDING)
                                        .id(UUID.randomUUID())
                                        .build();

                        given(studioService.createStudioJob(eq(userId), any(StudioJobRequest.class)))
                                        .willReturn(mockJob);

                        mockMvc.perform(post("/api/v1/studio/jobs")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                                        .andDo(print())
                                        .andExpect(status().isAccepted())
                                        .andExpect(jsonPath("$.jobId").exists())
                                        .andExpect(jsonPath("$.status").value("PENDING"));
                }

                @Test
                @DisplayName("필수 인코딩 설정이 누락된 경우 400 Bad Request를 반환하여 잘못된 작업이 워커로 전송되는 것을 차단한다")
                void createStudioJob_shouldReturn400_whenEncodingRequestMissing() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = createUserPrincipal(userId);

                        // EncodingRequest를 명시적으로 null로 설정하여 유효성 검사 실패 유도
                        AutoCreateJobRequest request = createAutoCreateJobRequest(JobType.AUTO_CREATE_VIDEO_FROM_DATA);
                        request.setEncodingRequest(null);

                        // when & then
                        mockMvc.perform(post("/api/v1/studio/jobs")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                                        .andDo(print())
                                        .andExpect(status().isBadRequest());
                }
        }

        @Nested
        @DisplayName("영상 작업 취소 API (POST /api/v1/studio/jobs/{jobId}/cancel)")
        class CancelJobTest {

                @Test
                @DisplayName("정상적인 작업 취소 요청 시 200 OK를 반환해야 한다")
                void cancelStudioJob_shouldReturn200_whenValidRequest() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UUID jobId = UUID.randomUUID();
                        UserPrincipal principal = createUserPrincipal(userId);

                        // when & then
                        mockMvc.perform(post("/api/v1/studio/jobs/{jobId}/cancel", jobId)
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON))
                                        .andDo(print())
                                        .andExpect(status().isOk());

                        // Verify service method called
                        Mockito.verify(studioService).cancelStudioJob(jobId, userId);
                }
        }

        // --- Factory Methods for Maintainability ---

        /**
         * [추출 이유] AutoCreateJobRequest는 다수의 중첩 DTO를 포함하므로, 테스트 코드 내에 직접 생성 시
         * 필드 하나만 변경되어도 모든 테스트 코드가 깨지는 'Fragile Test' 현상이 발생함. 이를 방지하기 위해 팩토리 메서드화.
         */
        private AutoCreateJobRequest createAutoCreateJobRequest(JobType jobType) {
                AutoCreateJobRequest request = new AutoCreateJobRequest();
                request.setJobType(jobType);
                request.setEncodingRequest(createValidEncodingRequest());
                return request;
        }

        private UserPrincipal createUserPrincipal(UUID userId) {
                return UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        }

        /**
         * [장애 대응] 실제 운영 환경에서 사용하는 표준 인코딩 규격(1080p, 30fps 등)을 기본값으로 세팅하여
         * 현실적인 데이터 환경에서의 테스트를 수행함.
         */
        private VideoEncodingRequestDto createValidEncodingRequest() {
                return VideoEncodingRequestDto.builder()
                                .videoId(UUID.randomUUID())
                                .videoTitle("운영 표준 테스트 영상")
                                .description("비동기 처리 정합성 검증용 데이터")
                                .sequence(1L)
                                .renderSettings(new RenderSettingsDto(
                                                new ResolutionDto(1080, 1920),
                                                30, 1.0, "mp4", "libx264", "2M", "#000000"))
                                .audio(new AudioSettingsDto(null, null))
                                .scenes(List.of(new SceneDto(1, 0, 5.0, null, null, null, null, null, null)))
                                .metadata(MetadataDto.builder()
                                                .originalUrl("https://bukae-studio.com/assets/1")
                                                .mallType("COUPANG")
                                                .build())
                                .build();
        }
}

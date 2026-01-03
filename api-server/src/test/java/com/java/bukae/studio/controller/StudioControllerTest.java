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
import com.java.bukae.studio.dto.AutoCreateJobRequest;
import com.java.bukae.studio.dto.StudioJobRequest;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

        // --- Security Mocks ---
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
        @DisplayName("영상 생성 요청(POST) 시 TypeInfo가 포함된 JSON을 정상적으로 받아 202 Accepted를 반환한다")
        void createStudioJob_shouldReturn202_whenValidParam() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                VideoEncodingRequestDto encodingReq = createValidEncodingRequest();

                AutoCreateJobRequest request = new AutoCreateJobRequest();
                request.setEncodingRequest(encodingReq);
                // [중요] @JsonTypeInfo(include = EXISTING_PROPERTY) 전략 사용 시, discriminator 필드를
                // 명시적으로 설정해야 함
                request.setJobType(JobType.AUTO_CREATE_VIDEO_FROM_DATA);

                StudioJob mockJob = StudioJob.builder()
                                .userId(userId)
                                .status(StudioJobStatus.PENDING)
                                .id(UUID.randomUUID())
                                .build();

                given(studioService.createStudioJob(eq(userId), any(StudioJobRequest.class))).willReturn(mockJob);

                // when & then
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
        @DisplayName("작업 상세 조회(GET) 시 본인의 작업이면 200 OK와 상세 정보를 반환한다")
        void getStudioJob_shouldReturn200_whenOwner() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UUID jobId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                StudioJob mockJob = StudioJob.builder()
                                .id(jobId)
                                .userId(userId)
                                .status(StudioJobStatus.COMPLETED)
                                .build();

                given(studioService.getStudioJob(jobId, userId)).willReturn(mockJob);

                // when & then
                mockMvc.perform(get("/api/v1/studio/jobs/{jobId}", jobId)
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities()))))
                                .andDo(print())
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.jobId").value(jobId.toString()))
                                .andExpect(jsonPath("$.status").value("COMPLETED"));
        }

        // --- Helper for minimal valid DTO ---
        private VideoEncodingRequestDto createValidEncodingRequest() {
                return VideoEncodingRequestDto.builder()
                                .videoId(UUID.randomUUID())
                                .videoTitle("Mock Title")
                                .description("Mock Desc")
                                .sequence(1L)
                                .renderSettings(new RenderSettingsDto(
                                                new ResolutionDto(1080, 1920),
                                                30,
                                                1.0,
                                                "mp4",
                                                "libx264",
                                                "2M",
                                                "#000000"))
                                .audio(new AudioSettingsDto(null, null)) // Assuming @Valid allows null here since no
                                                                         // @NotNull inside?
                                .scenes(List.of(new SceneDto(
                                                1, 0, 5.0, null, null, null, null, null)))
                                .metadata(MetadataDto.builder()
                                                .originalUrl("http://original.com")
                                                .mallType("COUPANG")
                                                .build())
                                .build();
        }
}

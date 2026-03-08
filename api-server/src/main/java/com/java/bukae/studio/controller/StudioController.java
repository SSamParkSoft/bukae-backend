package com.java.bukae.studio.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.controller.docs.StudioControllerDocs;
import com.java.bukae.studio.dto.request.StudioJobRequest;
import com.java.bukae.studio.dto.response.StudioJobCreateResponse;
import com.java.bukae.studio.dto.response.StudioJobDetailResponse;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.service.StudioService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/studio")
@RequiredArgsConstructor
public class StudioController implements StudioControllerDocs {

    private final StudioService studioService;
    private final ObjectMapper objectMapper;

    @Override
    @PostMapping("/jobs")
    public ResponseEntity<StudioJobCreateResponse> createStudioJob(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @RequestBody @Valid StudioJobRequest request) {
        UUID userId = userPrincipal.getId();

        try {
            String jsonPayload = objectMapper.writeValueAsString(request);
            log.info("🎬 [API] 영상 생성 요청 - User: {}, Type: {}\n📜 Payload: {}", userId, request.getJobType(),
                    jsonPayload);
        } catch (Exception e) {
            log.warn("⚠️ [API] 요청 로깅 실패", e);
        }

        StudioJob job = studioService.createStudioJob(userId, request);

        return ResponseEntity.accepted()
                .body(StudioJobCreateResponse.from(job));
    }

    @Override
    @GetMapping("/jobs/{jobId}")
    public ResponseEntity<StudioJobDetailResponse> getStudioJob(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @PathVariable UUID jobId) {
        log.info("🔍 [API] 영상 작업 상세 조회 - User: {}, Job: {}", userPrincipal.getId(), jobId);

        StudioJob job = studioService.getStudioJob(jobId, userPrincipal.getId());

        return ResponseEntity.ok(StudioJobDetailResponse.from(job));
    }

    @Override
    @PostMapping("/jobs/{jobId}/cancel")
    public ResponseEntity<Void> cancelStudioJob(
            @AuthenticationPrincipal UserPrincipal userPrincipal,
            @PathVariable UUID jobId) {
        studioService.cancelStudioJob(jobId, userPrincipal.getId());
        return ResponseEntity.ok().build();
    }
}

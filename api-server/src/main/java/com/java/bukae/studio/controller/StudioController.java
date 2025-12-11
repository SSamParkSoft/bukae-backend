package com.java.bukae.studio.controller;

import com.java.bukae.studio.dto.*;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.service.StudioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "Video Production API", description = "영상 생성 및 제작 상태 관리")
@RestController
@RequestMapping("/api/v1/studio")
@RequiredArgsConstructor
public class StudioController {

    private final StudioService studioService;
    private static final UUID DUMMY_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    @Operation(summary = "영상 생성 요청")
    @PostMapping("/jobs")
    public ResponseEntity<StudioJobCreateResponse> createStudioJob(@Valid @RequestBody StudioJobRequest request) {
        StudioJob createdJob = studioService.createStudioJob(request);

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(StudioJobCreateResponse.from(createdJob));
    }

    @Operation(summary = "영상 제작 상태 조회")
    @GetMapping("/jobs/{jobId}")
    public ResponseEntity<StudioJobDetailResponse> getStudioJob(@PathVariable UUID jobId) {
        StudioJob job = studioService.getStudioJobById(jobId);

        return ResponseEntity.ok(StudioJobDetailResponse.from(job));
    }

    @Operation(summary = "영상 제작 상태 업데이트 (Worker용)")
    @PatchMapping("/jobs/{jobId}/status")
    public ResponseEntity<StudioJob> updateStudioJobStatus(
            @PathVariable UUID jobId,
            @Valid @RequestBody StudioJobStatusUpdateRequest request) {
        StudioJob updatedJob = studioService.updateStudioJobStatus(jobId, request);
        return ResponseEntity.ok(updatedJob);
    }

    @Operation(summary = "영상 제목 및 설명 생성 (AI)", description = "AI 제목 생성 및 유저 영상 순번에 따른 설명을 반환합니다.")
    @PostMapping("/jobs/title")
    public ResponseEntity<CreateTitleResponse> createTitle(
            @Valid @RequestBody CreateTitleRequest request
            // 추후에는 @AuthenticationPrincipal로 유저 ID를 받아야 합니다.
    ) {
        // [수정] userId를 같이 넘겨줌
        CreateTitleResponse response = studioService.createVideoTitle(
                DUMMY_USER_ID, // 실제 서비스 시: userDetails.getId()
                request.productDescription(),
                request.script()
        );

        return ResponseEntity.ok(response);
    }
}
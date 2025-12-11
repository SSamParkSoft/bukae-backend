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

    @Operation(summary = "영상 제목 자동 생성 (AI)", description = "상품 설명과 대본을 분석하여 유튜브용 어그로성 제목을 생성합니다.")
    @PostMapping("/jobs/title")
    public ResponseEntity<CreateTitleResponse> createTitle(@Valid @RequestBody CreateTitleRequest request) { // @Valid 추가 권장

        String generatedTitle = studioService.createVideoTitle(
                request.productDescription(),
                request.script()
        );

        return ResponseEntity.ok(new CreateTitleResponse(generatedTitle));
    }
}
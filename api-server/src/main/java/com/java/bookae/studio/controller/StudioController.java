package com.java.bookae.studio.controller;

import com.java.bookae.studio.dto.StudioJobRequest;
import com.java.bookae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bookae.studio.entity.StudioJob;
import com.java.bookae.studio.service.StudioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "Video Production API", description = "영상 생성 및 제작 상태 관리를 위한 API")
@RestController
@RequestMapping("/api/v1/studio")
@RequiredArgsConstructor
public class StudioController {

    private final StudioService studioService;

    @Operation(summary = "영상 생성 요청", description = "새로운 영상 생성 작업을 요청하고 큐에 추가합니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "202", description = "영상 생성 작업이 성공적으로 접수됨", content = @Content(schema = @Schema(implementation = StudioJob.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 형식", content = @Content(schema = @Schema(implementation = Error.class)))
    })
    @PostMapping("/jobs")
    public ResponseEntity<StudioJob> createStudioJob(@Valid @RequestBody StudioJobRequest request) {
        StudioJob createdJob = studioService.createStudioJob(request);
        return new ResponseEntity<>(createdJob, HttpStatus.ACCEPTED);
    }

    @Operation(summary = "영상 제작 상태 조회", description = "특정 ID를 가진 영상 제작 작업의 현재 상태를 조회합니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "영상 제작 상태 조회 성공", content = @Content(schema = @Schema(implementation = StudioJob.class))),
            @ApiResponse(responseCode = "404", description = "해당 ID의 영상 제작 작업을 찾을 수 없음", content = @Content(schema = @Schema(implementation = Error.class)))
    })
    @GetMapping("/jobs/{jobId}")
    public ResponseEntity<StudioJob> getStudioJob(@PathVariable UUID jobId) {
        StudioJob job = studioService.getStudioJobById(jobId);
        return ResponseEntity.ok(job);
    }

    @Operation(summary = "영상 제작 상태 업데이트", description = "특정 ID를 가진 영상 제작 작업의 상태를 업데이트합니다. (주로 Worker에서 사용)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "상태 업데이트 성공", content = @Content(schema = @Schema(implementation = StudioJob.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 형식", content = @Content(schema = @Schema(implementation = Error.class))),
            @ApiResponse(responseCode = "404", description = "해당 ID의 영상 제작 작업을 찾을 수 없음", content = @Content(schema = @Schema(implementation = Error.class)))
    })
    @PatchMapping("/jobs/{jobId}/status")
    public ResponseEntity<StudioJob> updateStudioJobStatus(
            @PathVariable UUID jobId,
            @Valid @RequestBody StudioJobStatusUpdateRequest request) {
        StudioJob updatedJob = studioService.updateStudioJobStatus(jobId, request);
        return ResponseEntity.ok(updatedJob);
    }
}

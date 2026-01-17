package com.java.bukae.studio.dto.job;

import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@Schema(description = "영상 생성 요청 결과 DTO (Job 생성됨)")
public class StudioJobCreateResponse {

    @Schema(description = "생성된 작업 ID (UUID)", example = "550e8400-e29b-41d4-a716-446655440000")
    private UUID jobId;

    @Schema(description = "초기 작업 상태", example = "PENDING")
    private StudioJobStatus status;

    @Schema(description = "작업 생성 시간", example = "2025-12-14T15:00:00")
    private LocalDateTime createdAt;

    @Schema(description = "응답 메시지", example = "영상 생성 작업이 성공적으로 요청되었습니다.")
    private String message;

    public static StudioJobCreateResponse from(StudioJob job) {
        return StudioJobCreateResponse.builder()
                .jobId(job.getId())
                .status(job.getStatus())
                .createdAt(job.getCreatedAt())
                .message("영상 생성 작업이 성공적으로 요청되었습니다.")
                .build();
    }
}
package com.java.bukae.studio.dto.job;

import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@Builder
@Schema(description = "영상 제작 상태 상세 조회 응답")
public class StudioJobDetailResponse {

    @Schema(description = "작업 ID", example = "550e8400-e29b-41d4-a716-446655440000")
    private UUID jobId;

    @Schema(description = "요청자 User ID")
    private UUID userId;

    @Schema(description = "작업 유형", example = "AUTO_CREATE_SHORTS")
    private JobType jobType;

    @Schema(description = "현재 진행 상태", example = "PROCESSING")
    private StudioJobStatus status;

    @Schema(description = "진행률 및 상세 메시지 (JSON)", example = "{\"percent\": 45, \"message\": \"AI 렌더링 중...\"}")
    private Map<String, Object> progressDetail;

    @Schema(description = "작업 요청 원본 데이터 (옵션 확인용)")
    private VideoEncodingRequestDto requestPayload;

    @Schema(description = "실패 시 에러 사유")
    private String errorMessage;

    @Schema(description = "완성된 영상 URL (성공 시)", example = "https://cdn.example.com/result.mp4")
    private String resultVideoUrl;

    @Schema(description = "요청 시간")
    private LocalDateTime createdAt;

    @Schema(description = "마지막 업데이트 시간")
    private LocalDateTime updatedAt;

    public static StudioJobDetailResponse from(StudioJob job) {
        return StudioJobDetailResponse.builder()
                .jobId(job.getId())
                .userId(job.getUserId())
                .jobType(job.getJobType())
                .status(job.getStatus())
                .progressDetail(job.getProgressDetail())
                .requestPayload(job.getRequestPayload())
                .errorMessage(job.getErrorMessage())
                .resultVideoUrl(job.getResultVideoUrl())
                .createdAt(job.getCreatedAt())
                .updatedAt(job.getUpdatedAt())
                .build();
    }
}
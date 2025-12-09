package com.java.bukae.studio.dto;

import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@Builder
public class StudioJobDetailResponse {

    private UUID jobId;
    private UUID userId;
    private JobType jobType;
    private StudioJobStatus status;

    private Map<String, Object> progressDetail;

    private VideoEncodingRequestDto requestPayload;

    private String errorMessage;
    private String resultVideoUrl;

    private LocalDateTime createdAt;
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
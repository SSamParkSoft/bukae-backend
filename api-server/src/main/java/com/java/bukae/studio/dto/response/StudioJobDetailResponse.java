package com.java.bukae.studio.dto.response;

import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudioJobDetailResponse {
    private UUID jobId;
    private UUID userId;
    private JobType jobType;
    private StudioJobStatus status;
    private Map<String, Object> progressDetail;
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
                .errorMessage(job.getErrorMessage())
                .resultVideoUrl(job.getResultVideoUrl())
                .createdAt(job.getCreatedAt())
                .updatedAt(job.getUpdatedAt())
                .build();
    }
}

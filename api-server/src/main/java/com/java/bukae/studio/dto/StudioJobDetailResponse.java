package com.java.bukae.studio.dto;

import com.java.bukae.studio.entity.JobType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
public class StudioJobDetailResponse {

    private UUID jobId;
    private UUID userId;
    private JobType jobType;
    private StudioJobStatus status;

    private List<ImageScriptPair> imageScriptPairs;

    private String progressDetail;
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
                .imageScriptPairs(job.getImageScriptPairs())
                .progressDetail(job.getProgressDetail())
                .errorMessage(job.getErrorMessage())
                .resultVideoUrl(job.getResultVideoUrl())
                .createdAt(job.getCreatedAt())
                .updatedAt(job.getUpdatedAt())
                .build();
    }
}
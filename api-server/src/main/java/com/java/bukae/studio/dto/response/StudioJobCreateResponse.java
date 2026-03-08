package com.java.bukae.studio.dto.response;

import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudioJobCreateResponse {
    private UUID jobId;
    private StudioJobStatus status;
    private LocalDateTime createdAt;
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

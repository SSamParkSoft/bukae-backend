package com.java.bukae.agent.dto.response;

import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.JobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "에이전트 파이프라인 생성 결과 응답 DTO")
public class AgentJobResponse {

    @Schema(description = "부여된 고유 작업 ID (UUID 형식, SSE 구독 시 사용)", example = "123e4567-e89b-12d3-a456-426614174000")
    private UUID jobId;

    @Schema(description = "현재 작업 상태 (초기 생성 시 항상 PENDING)", example = "PENDING")
    private JobStatus status;

    @Schema(description = "작업 생성 시각")
    private LocalDateTime createdAt;

    @Schema(description = "작업 내 통합 결과물 데이터 맵 (가이드, 스크립트 등 URL 모음)")
    private Map<String, Object> resultData;

    public static AgentJobResponse fromEntity(AgentJob job) {
        return AgentJobResponse.builder()
                .jobId(job.getId())
                .status(job.getStatus())
                .createdAt(job.getCreatedAt())
                .resultData(job.getResultData())
                .build();
    }
}

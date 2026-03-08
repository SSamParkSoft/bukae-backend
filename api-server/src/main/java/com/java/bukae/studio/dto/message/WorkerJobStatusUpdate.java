package com.java.bukae.studio.dto.message;

import com.java.bukae.studio.entity.StudioJobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Worker -> Server 작업 상태 전송 DTO (메시지 큐 페이로드)")
public class WorkerJobStatusUpdate {

    @Schema(description = "작업 ID", example = "550e8400-e29b-41d4-a716-446655440000")
    private UUID jobId;

    @Schema(description = "현재 상태", example = "COMPLETED")
    private StudioJobStatus status;

    @Schema(description = "진행 상세 정보", example = "{\"progress\": 100, \"message\": \"완료\"}")
    private Map<String, Object> progressDetail;

    @Schema(description = "결과 영상 URL")
    private String resultVideoUrl;

    @Schema(description = "에러 메시지")
    private String errorMessage;
}

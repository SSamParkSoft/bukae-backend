package com.java.bukae.studio.dto;

import com.java.bukae.studio.entity.StudioJobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.Map;

@Data
@Schema(description = "작업 상태 업데이트 요청 DTO (Worker용)")
public class StudioJobStatusUpdateRequest {

    @Schema(description = "변경할 상태", example = "PROCESSING")
    private StudioJobStatus status;

    @Schema(description = "진행률 상세 정보", example = "{\"progress\": 50, \"message\": \"오디오 병합 중\"}")
    private Map<String, Object> progressDetail;

    @Schema(description = "완성된 영상 URL (완료 시)", example = "https://cdn.supabase.co/video.mp4")
    private String resultVideoUrl;

    @Schema(description = "에러 메시지 (실패 시)", example = "FFmpeg 렌더링 오류")
    private String errorMessage;
}
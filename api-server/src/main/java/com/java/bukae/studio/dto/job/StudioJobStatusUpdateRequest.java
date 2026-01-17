package com.java.bukae.studio.dto.job;

import com.java.bukae.studio.entity.StudioJobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * [스튜디오 작업 상태 업데이트 요청 DTO]
 * 용도: 외부 워커(Worker)로부터 받은 작업 결과를 내부 서비스 계층으로 전달하거나
 * 상태 변경 API의 Request Body로 사용됩니다.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "영상 작업 상태 및 결과 업데이트를 위한 요청 객체")
public class StudioJobStatusUpdateRequest {

    @NotNull(message = "변경할 상태값은 필수입니다.")
    @Schema(
            description = "변경할 작업 상태",
            example = "PROCESSING",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    private StudioJobStatus status;

    /**
     * 진행 상황에 대한 상세 JSON 데이터입니다.
     * 예: {"percent": 45, "current_task": "오디오 합성", "remaining_sec": 120}
     */
    @Schema(
            description = "진행률 상세 정보 (Key-Value 형식의 자유 포맷)",
            example = "{\"progress\": 50, \"message\": \"오디오 병합 중\"}"
    )
    private Map<String, Object> progressDetail;

    @Schema(
            description = "최종 생성된 영상의 저장 경로 (상태가 COMPLETED일 때 필수)",
            example = "https://cdn.example.com/outputs/video_12345.mp4"
    )
    private String resultVideoUrl;

    @Schema(
            description = "작업 실패 시 원인 메시지 (상태가 FAILED일 때 필수)",
            example = "이미지 리소스 다운로드 시간 초과 (Timeout)"
    )
    private String errorMessage;

    // --- 비즈니스 편의 메서드 ---

    /**
     * 현재 요청이 '최종 완료' 상태인지 확인합니다.
     */
    public boolean isFinalStatus() {
        return this.status == StudioJobStatus.COMPLETED || this.status == StudioJobStatus.FAILED;
    }

    /**
     * 에러 메시지 보유 여부를 확인합니다.
     */
    public boolean hasError() {
        return this.errorMessage != null && !this.errorMessage.isBlank();
    }
}
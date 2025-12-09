package com.java.bukae.studio.dto;

import com.java.bukae.studio.entity.StudioJobStatus;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;
import java.util.UUID;

/**
 * [Worker -> Server] 작업 상태 업데이트 요청 DTO
 * Python Worker가 작업 진행률이나 완료/실패 결과를 Spring Server로 보낼 때 사용합니다.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WorkerJobStatusUpdate {

    // 작업 ID (DB PK)
    private UUID jobId;

    // 변경할 상태 (PROCESSING, COMPLETED, FAILED)
    private StudioJobStatus status;

    /**
     * [수정됨] 진행 상세 정보 (String -> Map)
     * Worker가 보내는 구조화된 JSON 데이터를 그대로 받습니다.
     * 예: { "progress": 45, "message": "Rendering Scene 2", "time_remaining": 12 }
     */
    private Map<String, Object> progressDetail;

    // 완료 시 생성된 영상의 S3 URL
    private String resultVideoUrl;

    // 실패 시 에러 메시지
    private String errorMessage;
}
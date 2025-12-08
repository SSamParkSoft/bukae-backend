package com.java.bukae.studio.dto;

import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * [RabbitMQ 메시지 DTO]
 * Spring Boot -> RabbitMQ -> Python Worker 흐름으로 전달되는 페이로드입니다.
 * 작업의 메타 정보(ID, 타입)와 실제 렌더링에 필요한 데이터(payload)를 포함합니다.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudioTaskMessage implements Serializable {

    // 작업 고유 ID (DB의 PK, UUID.toString())
    // Worker가 작업 완료 후 상태 업데이트 API 호출 시 사용
    private String jobId;

    // 요청자 ID (로깅 및 추적용)
    private String userId;

    // 대상 상품 ID (로깅 및 데이터 추적용)
    private String productId;

    // 작업 유형 (예: "AUTO_CREATE_VIDEO_FROM_DATA")
    // Worker 내부에서 처리 로직을 분기할 때 사용
    private String jobType;

    /**
     * [핵심] 렌더링 명세서 (Payload)
     * 프론트엔드에서 넘어온 타임라인, 에셋 URL, 효과 설정 등
     * 영상 제작에 필요한 모든 구체적인 정보가 담겨 있습니다.
     */
    private VideoEncodingRequestDto payload;
}
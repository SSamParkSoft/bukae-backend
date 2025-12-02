package com.java.bukae.studio.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * RabbitMQ를 통해 Python Worker로 전달되는 작업 메시지 DTO입니다.
 * Java와 Python 간의 JSON 통신을 위해 사용됩니다.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudioTaskMessage implements Serializable {

    private String jobId;       // 작업 고유 ID (UUID -> String)
    private String userId;      // 요청자 ID (UUID -> String)
    private String productId;   // 대상 상품 ID (UUID -> String)
    private String jobType;     // 작업 유형 (Enum Name)

    // 실제 영상 생성에 필요한 데이터 (이미지 ID + 스크립트 리스트)
    private List<ImageScriptPair> imageScriptPairs;
}
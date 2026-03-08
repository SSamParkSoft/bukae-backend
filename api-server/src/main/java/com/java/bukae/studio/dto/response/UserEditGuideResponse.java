package com.java.bukae.studio.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "사용자 직접 촬영 2단계 가이드 생성 결과 DTO")
public class UserEditGuideResponse {

    @Schema(description = "장면 번호", example = "1")
    private int scene;

    @Schema(description = "나레이션 (대본)", example = "안녕하세요! 오늘은 떡볶이를 만들어볼게요.")
    private String script;

    @Schema(description = "촬영 가이드 (지문)", example = "제품 패키지를 정면으로 들어 보여주세요.")
    private String actionGuide;

    @Schema(description = "권장 지속 시간 (초)", example = "3.0")
    private Double duration;
}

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
@Schema(description = "사용자 직접 촬영 1단계 대본 응답 DTO")
public class UserEditScriptResponse {

    @Schema(description = "scene 번호", example = "1")
    private int scene;

    @Schema(description = "생성된 AI 나레이션 스크립트", example = "집에서도 즐기는 홈카페, 준비되셨나요?")
    private String script;

    @Schema(description = "권장 지속 시간(초 단위)", example = "3.5")
    private Double duration;
}

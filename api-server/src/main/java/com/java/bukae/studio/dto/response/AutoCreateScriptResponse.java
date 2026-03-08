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
@Schema(description = "AI 대본 생성 결과 DTO")
public class AutoCreateScriptResponse {

    @Schema(description = "매칭된 이미지 URL", example = "https://cdn.mysite.com/img1.jpg")
    private String imageUrl;

    @Schema(description = "해당 이미지에 대한 대본(나레이션)", example = "이 떡볶이의 쫄깃함이 보이시나요? 단 5분이면 완성됩니다.")
    private String script;
}

package com.java.bukae.studio.dto.encoding.style;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "폰트(Font) 상세 설정")
public record FontDto(

        @NotBlank
        @Schema(description = "폰트 패밀리명 (시스템에 설치된 폰트)", example = "Pretendard")
        String family,

        @Min(1)
        @Schema(description = "폰트 크기 (px 단위)", example = "80")
        int size,

        @Schema(
                description = "폰트 굵기 (Weight)",
                example = "700",
                allowableValues = {"normal", "bold", "100", "200", "300", "400", "500", "600", "700", "800", "900"}
        )
        String weight,

        @Schema(
                description = "폰트 스타일",
                example = "normal",
                allowableValues = {"normal", "italic"}
        )
        String style
) {}
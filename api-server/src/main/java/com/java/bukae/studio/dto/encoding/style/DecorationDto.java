package com.java.bukae.studio.dto.encoding.style;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "텍스트 장식(Decoration) 설정")
public record DecorationDto(

        @Schema(description = "밑줄(Underline) 적용 여부", example = "false")
        boolean underline,

        @Schema(description = "이탤릭(Italic) 기울임 여부", example = "false")
        boolean italic
) {}
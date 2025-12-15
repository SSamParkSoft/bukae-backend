package com.java.bukae.studio.dto.encoding.layer;

import com.java.bukae.studio.dto.encoding.style.*;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

@Schema(description = "자막(텍스트) 레이어 오버레이 설정")
public record TextOverlayDto(

        @Schema(description = "자막 내용", example = "이 제품의 특징은 무엇일까요?")
        String content,

        @Schema(description = "화면 표시 여부", example = "true")
        boolean visible,

        @Valid
        @Schema(description = "폰트 설정 (서체, 크기 등)")
        FontDto font,

        @Pattern(regexp = "^#([A-Fa-f0-9]{6})$")
        @Schema(description = "글자 색상 (Hex Code)", example = "#FFFFFF")
        String color,

        @Valid
        @Schema(description = "외곽선(Stroke) 설정")
        StrokeDto stroke,

        @Valid
        @Schema(description = "그림자(Shadow) 설정")
        ShadowDto shadow,

        @Valid
        @Schema(description = "꾸미기 요소 (형광펜, 배경박스 등)")
        DecorationDto decoration,

        @Schema(
                description = "텍스트 정렬 방식",
                example = "center",
                allowableValues = {"left", "center", "right"}
        )
        String alignment,

        @Valid
        @Schema(description = "위치 및 회전 변환 정보")
        TransformDto transform
) {}
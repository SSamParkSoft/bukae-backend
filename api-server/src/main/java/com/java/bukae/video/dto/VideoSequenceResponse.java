package com.java.bukae.video.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "영상 시퀀스 발급 응답")
public record VideoSequenceResponse(
        @Schema(description = "발급된 영상 시퀀스 번호", example = "5")
        Long sequence
) {
}
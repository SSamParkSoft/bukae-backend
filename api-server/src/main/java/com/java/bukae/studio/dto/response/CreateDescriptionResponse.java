package com.java.bukae.studio.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "AI 영상 상세설명 생성 응답")
public record CreateDescriptionResponse(
        @Schema(description = "AI가 생성한 플랫폼 최적화 상세설명", example = "구매 링크: ... \n영상이 도움이 되셨다면 구독과 좋아요 부탁드립니다!")
        String description
) {
}

package com.java.bukae.user.dto.plan;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ProGiftGrantResponse(
        UUID requestId,
        UUID userId,
        String email,
        @Schema(description = "선물 이용 시작 시각 (한국 시간)") OffsetDateTime startsAt,
        @Schema(description = "선물 이용 종료 시각 (한국 시간, 이 시각은 이용 기간에서 제외)") OffsetDateTime endsAt
) {}

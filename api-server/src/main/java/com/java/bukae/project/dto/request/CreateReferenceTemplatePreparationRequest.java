package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(description = "레퍼런스 템플릿 준비 요청")
public record CreateReferenceTemplatePreparationRequest(
        @Schema(description = "템플릿화할 완료 benchmark analysis ID. 생략 시 최신 완료 분석 사용")
        UUID benchmarkAnalysisId
) {
}

package com.java.bukae.studio.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * [Studio Meta 공용 요청 DTO]
 * 영상의 제목, 상세설명, 해시태그 생성에 필요한 공통 컨텍스트를 담습니다.
 */
@Schema(description = "AI 메타데이터(제목/설명/태그) 생성 요청 정보")
public record StudioMetaRequest(

        @Schema(
                description = "상품 상세 설명 (AI 분석의 핵심 컨텍스트)",
                example = "이 무선 이어폰은 노이즈 캔슬링이 뛰어나고 배터리가 24시간 지속됩니다.",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        @NotBlank(message = "상품 설명은 필수입니다.")
        @Size(max = 1000, message = "상품 설명은 최대 1000자까지 입력 가능합니다.") // 실무적 관점에서 500자보다 조금 더 여유를 둠
        String productDescription,

        @Schema(
                description = "영상 전체 대본 (키워드 추출 및 맥락 파악용)",
                example = "Scene 1: 안녕하세요! 오늘은 가성비 끝판왕을 소개합니다...",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        @NotBlank(message = "영상 대본은 필수입니다.")
        String script
) {
    // 기존 CreateTitleRequest를 이 클래스로 대체하여 사용 가능합니다.
}

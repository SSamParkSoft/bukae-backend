package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "카테고리별 intake 폼 제출 요청")
public record SubmitIntakeRequest(
        @NotBlank(message = "카테고리는 필수입니다.")
        @Schema(description = "콘텐츠 카테고리", example = "PRODUCT_PROMOTION")
        String category,

        @Valid
        @NotNull(message = "payload는 필수입니다.")
        IntakePayload payload
) {

    @Schema(description = "카테고리 공통 intake payload")
    public record IntakePayload(
            @Size(max = 2000, message = "상품 URL은 2000자를 초과할 수 없습니다.")
            @Schema(description = "상품 URL", example = "https://example.com/item/123")
            String productUrl,

            @Size(max = 200, message = "상품명은 200자를 초과할 수 없습니다.")
            @Schema(description = "상품명", example = "에어슬림 무선 청소기")
            String productName,

            @Size(max = 500, message = "한 줄 소개는 500자를 초과할 수 없습니다.")
            @Schema(description = "한 줄 소개", example = "좁은 공간에서도 빠르게 쓰기 좋은 가벼운 무선 청소기")
            String oneLineIntro,

            @Size(max = 1000, message = "핵심 문제는 1000자를 초과할 수 없습니다.")
            @Schema(description = "핵심 문제/불편", example = "무거운 청소기는 자주 꺼내 쓰기 부담스럽다")
            String coreProblem,

            @Size(max = 10, message = "핵심 장점은 최대 10개까지 입력할 수 있습니다.")
            @Schema(description = "핵심 장점", example = "[\"가볍다\", \"보관이 쉽다\"]")
            List<@NotBlank(message = "핵심 장점에는 빈 값을 넣을 수 없습니다.") String> coreBenefits,

            @Size(max = 10, message = "신뢰 근거는 최대 10개까지 입력할 수 있습니다.")
            @Schema(description = "신뢰 근거", example = "[\"초경량 설계\", \"원룸 실사용 적합\"]")
            List<@NotBlank(message = "신뢰 근거에는 빈 값을 넣을 수 없습니다.") String> proofPoints,

            @Size(max = 500, message = "가격/혜택은 500자를 초과할 수 없습니다.")
            @Schema(description = "가격/혜택", example = "출시 할인 15%")
            String priceOrOffer,

            @Size(max = 500, message = "타겟 고객은 500자를 초과할 수 없습니다.")
            @Schema(description = "타겟 고객", example = "20~30대 1인가구")
            String targetCustomer,

            @Size(max = 300, message = "CTA 목표는 300자를 초과할 수 없습니다.")
            @Schema(description = "CTA 목표", example = "상세페이지 클릭 유도")
            String ctaGoal,

            @Size(max = 100, message = "얼굴 노출 계획은 100자를 초과할 수 없습니다.")
            @Schema(description = "얼굴 노출 여부", example = "optional")
            String faceExposurePlan,

            @Size(max = 100, message = "나레이션 방식은 100자를 초과할 수 없습니다.")
            @Schema(description = "나레이션 방식", example = "voiceover")
            String narrationStyle,

            @Positive(message = "원하는 길이는 1초 이상이어야 합니다.")
            @Schema(description = "원하는 길이(초)", example = "25")
            Integer targetDurationSec,

            @Size(max = 10, message = "업로드 플랫폼은 최대 10개까지 입력할 수 있습니다.")
            @Schema(description = "업로드 플랫폼", example = "[\"YOUTUBE\", \"INSTAGRAM\"]")
            List<@NotBlank(message = "업로드 플랫폼에는 빈 값을 넣을 수 없습니다.") String> uploadPlatforms,

            @Schema(description = "직접 촬영 예정 여부", example = "true")
            Boolean shootPlanned,

            @Size(max = 200, message = "촬영 환경은 200자를 초과할 수 없습니다.")
            @Schema(description = "촬영 환경", example = "집, 사무실, 차량")
            String shootEnvironment,

            @Size(max = 10, message = "꼭 넣고 싶은 문구는 최대 10개까지 입력할 수 있습니다.")
            @Schema(description = "꼭 넣고 싶은 문구", example = "[\"가볍게 꺼내 쓴다\"]")
            List<@NotBlank(message = "필수 문구에는 빈 값을 넣을 수 없습니다.") String> mustIncludePhrases,

            @Size(max = 10, message = "피하고 싶은 표현은 최대 10개까지 입력할 수 있습니다.")
            @Schema(description = "피하고 싶은 표현", example = "[\"평생 고장 안 남\"]")
            List<@NotBlank(message = "회피 문구에는 빈 값을 넣을 수 없습니다.") String> avoidPhrases
    ) {
    }
}

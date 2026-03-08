package com.java.bukae.agent.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Schema(description = "에이전트 파이프라인 시작을 위한 영상/상품 소싱 요청 DTO")
public class AgentJobCreateRequest {

    @Schema(description = "스타일 및 컷 편집 벤치마킹 분석을 위한 타겟 원본 영상 URL (YouTube, Instagram, TikTok 등 지원)", example = "https://www.youtube.com/shorts/abcd12345")
    @NotBlank(message = "벤치마킹할 영상의 URL은 필수입니다.")
    private String videoUrl;

    @Schema(description = "판매할 상품의 상세 페이지 URL (null 허용, 크롤링 및 정보 추출용)", example = "https://www.aliexpress.com/item/100500.html", nullable = true)
    private String productInfoUrl;

    @Schema(description = "유저가 직접 강조하고 싶은 상품의 핵심 소구점이나 텍스트 (null 허용)", example = "이 제품은 3초만에 옷을 접어주는 마법의 템입니다. 가격은 단돈 1만원!", nullable = true)
    private String productInfoText;

    @Schema(description = "영상 편집이나 자막 배치 시 참조/가공할 추가 상품 이미지들의 외부 호스팅 URL (선택 사항)", nullable = true)
    private List<String> productImageUrls;
}

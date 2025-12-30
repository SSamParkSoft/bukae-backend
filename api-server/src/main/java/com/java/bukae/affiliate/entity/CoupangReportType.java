package com.java.bukae.affiliate.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * <h2>쿠팡 리포트 타입 엔티티</h2>
 * <p>
 * 운영 환경에서 API 엔드포인트 오타로 인한 장애를 방지하기 위해
 * 모든 경로 지식을 이 Enum 내부에 캡슐화합니다.
 * </p>
 */
@Getter
@RequiredArgsConstructor
public enum CoupangReportType {

    // 일반 실적 그룹
    CLICKS("clicks", false),
    ORDERS("orders", false),
    CANCELS("cancels", false),
    COMMISSION("commission", false),

    // 광고 실적 그룹 (경로에 /ads 추가 필요)
    ADS_IMPRESSION("impression-click", true),
    ADS_ORDERS("orders", true),
    ADS_CANCELS("cancels", true),
    ADS_PERFORMANCE("performance", true),
    ADS_COMMISSION("commission", true);

    private final String path;
    private final boolean isAds;

    /**
     * 최종 API 경로를 조합합니다.
     * 외부 API 스펙 변경 시 이 메서드만 수정하면 되므로 변경 영향도가 낮습니다.
     */
    public String getApiUrlPath() {
        String base = "/v2/providers/affiliate_open_api/apis/openapi/v1/reports";
        return isAds ? base + "/ads/" + path : base + "/" + path;
    }
}
package com.java.bukae.external.coupang.dto;

import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 쿠팡 파트너스 딥링크 생성 요청 DTO
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CoupangDeeplinkRequest {
    private List<String> coupangUrls;
    private String subId;

    @Builder
    public CoupangDeeplinkRequest(List<String> coupangUrls, String subId) {
        this.coupangUrls = coupangUrls;
        this.subId = subId;
    }
}

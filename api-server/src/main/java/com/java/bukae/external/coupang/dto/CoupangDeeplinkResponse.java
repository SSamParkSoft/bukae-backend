package com.java.bukae.external.coupang.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 쿠팡 파트너스 딥링크 생성 응답 DTO
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CoupangDeeplinkResponse {
    private String rCode;
    private String rMessage;

    @JsonProperty("data")
    private List<DeeplinkData> data;

    @Getter
    @NoArgsConstructor(access = AccessLevel.PROTECTED)
    @AllArgsConstructor
    public static class DeeplinkData {
        private String originalUrl;
        private String shortenUrl;
        private String landingUrl;
    }

    public boolean isSuccess() {
        return "0".equals(rCode);
    }
}

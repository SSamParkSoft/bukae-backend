package com.java.bukae.external.coupang.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.List;

/**
 * 쿠팡 파트너스 딥링크(DeepLink) API DTO
 */
public class CoupangDeeplinkDto {

    @Getter
    @NoArgsConstructor(access = AccessLevel.PROTECTED)
    public static class Request {
        private List<String> coupangUrls;
        private String subId;

        @Builder
        public Request(List<String> coupangUrls, String subId) {
            this.coupangUrls = coupangUrls;
            this.subId = subId;
        }
    }

    @Getter
    @NoArgsConstructor(access = AccessLevel.PROTECTED)
    public static class Response {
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
}

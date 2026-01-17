package com.java.bukae.product.dto.coupang;

import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

public class DeeplinkDto {

    @Getter
    @NoArgsConstructor
    public static class Request {
        private List<String> coupangUrls;
        private String subId;
    }

    @Getter
    @Builder
    public static class Response {
        private String originalUrl;
        private String shortenUrl;
        private String landingUrl;
    }
}

package com.java.bukae.studio.dto.encoding.config;

// 부가 정보
public record MetadataDto(
        // 생성 일시 (ISO 8601 문자열)
        String createdAt,

        // 요청 플랫폼 ("web", "ios", "android")
        String platform
) {}
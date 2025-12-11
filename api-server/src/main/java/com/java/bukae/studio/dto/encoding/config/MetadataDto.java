package com.java.bukae.studio.dto.encoding.config;

import lombok.Builder;

// 영상 생성 요청 시 넘어오는 메타데이터
@Builder(toBuilder = true)
public record MetadataDto(
        String originalUrl,   // [입력] 상품 원본 주소 (https://coupang.com/vp/...)
        String partnersLink,  // [선택] 유저가 직접 만든 파트너스 주소 (없으면 서버가 채움)
        String mallType       // [필수] "COUPANG"
) {}
package com.java.bukae.studio.dto.encoding.layer;

import com.java.bukae.studio.dto.encoding.style.TransformDto;

public record ImageLayerDto(
        String url,  // 이미지 S3 URL

        // 맞춤 방식: "cover"(꽉채움), "contain"(다보임), "fill"(늘림)
        String fit,

        // 위치/크기 변환 정보
        TransformDto transform
) {}
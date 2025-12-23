package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;

public record ProductSearchRequest(
        String query,
        MallType targetMall,
        String userTrackingId // ✨ 추가: 사용자의 알리 트래킹 ID
) {}
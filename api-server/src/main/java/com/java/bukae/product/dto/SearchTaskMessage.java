package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;

public record SearchTaskMessage(
        String correlationId,
        String query,
        MallType targetMall,
        String userTrackingId // ✨ 추가
) {}
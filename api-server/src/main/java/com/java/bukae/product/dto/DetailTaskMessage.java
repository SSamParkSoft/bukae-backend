package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;

/**
 * [Message] RabbitMQ 전송용 비동기 작업 메시지
 */
public record DetailTaskMessage(
        String correlationId,
        String productId,
        MallType targetMall,
        String userTrackingId
) {}

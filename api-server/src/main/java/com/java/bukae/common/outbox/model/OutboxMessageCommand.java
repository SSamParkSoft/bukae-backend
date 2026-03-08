package com.java.bukae.common.outbox.model;

import java.util.Map;

public record OutboxMessageCommand(
        String exchangeName,
        String routingKey,
        Object payload,
        Map<String, Object> headers
) {}

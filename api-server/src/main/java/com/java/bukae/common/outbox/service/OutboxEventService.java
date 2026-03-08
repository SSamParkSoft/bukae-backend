package com.java.bukae.common.outbox.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.common.outbox.entity.OutboxEvent;
import com.java.bukae.common.outbox.model.OutboxMessageCommand;
import com.java.bukae.common.outbox.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OutboxEventService {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public OutboxEvent enqueue(
            String aggregateType,
            String aggregateId,
            String eventType,
            OutboxMessageCommand messageCommand) {
        try {
            OutboxEvent event = OutboxEvent.pending(
                    aggregateType,
                    aggregateId,
                    eventType,
                    messageCommand.exchangeName(),
                    messageCommand.routingKey(),
                    objectMapper.writeValueAsString(messageCommand.payload()),
                    objectMapper.writeValueAsString(defaultHeaders(messageCommand.headers())),
                    LocalDateTime.now());
            return outboxEventRepository.save(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox payload", e);
        }
    }

    private Map<String, Object> defaultHeaders(Map<String, Object> headers) {
        return headers == null ? Map.of() : headers;
    }
}

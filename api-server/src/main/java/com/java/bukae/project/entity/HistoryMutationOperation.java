package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "history_mutation_operations")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class HistoryMutationOperation extends BaseTimeEntity {

    @Id
    @Column(name = "history_mutation_operation_id", nullable = false, columnDefinition = "uuid")
    private UUID historyMutationOperationId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "operation_type", nullable = false, length = 30)
    private String operationType;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "request_payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> requestPayload;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> responsePayload;

    public static HistoryMutationOperation create(
            UUID userId,
            String idempotencyKey,
            String operationType,
            String requestHash,
            Map<String, Object> requestPayload
    ) {
        return HistoryMutationOperation.builder()
                .historyMutationOperationId(UUID.randomUUID())
                .userId(userId)
                .idempotencyKey(idempotencyKey)
                .operationType(operationType)
                .requestHash(requestHash)
                .requestPayload(requestPayload)
                .responsePayload(Map.of())
                .build();
    }

    public void recordResponse(Map<String, Object> responsePayload) {
        this.responsePayload = responsePayload;
    }
}

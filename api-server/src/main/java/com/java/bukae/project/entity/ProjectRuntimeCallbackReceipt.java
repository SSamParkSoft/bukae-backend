package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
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
@Table(
        name = "project_runtime_callback_receipts",
        indexes = {
                @Index(name = "idx_project_runtime_callback_receipts_project_id", columnList = "project_id"),
                @Index(name = "idx_project_runtime_callback_receipts_callback_type", columnList = "callback_type")
        },
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_project_runtime_callback_receipts_idempotency_key",
                        columnNames = "idempotency_key"
                )
        }
)
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProjectRuntimeCallbackReceipt extends BaseTimeEntity {

    @Id
    @Column(name = "receipt_id", nullable = false, columnDefinition = "uuid")
    private UUID receiptId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "callback_type", nullable = false, length = 80)
    private String callbackType;

    @Column(name = "idempotency_key", nullable = false, length = 160)
    private String idempotencyKey;

    @Column(name = "payload_digest", nullable = false, length = 128)
    private String payloadDigest;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    public static ProjectRuntimeCallbackReceipt received(
            UUID projectId,
            String callbackType,
            String idempotencyKey,
            String payloadDigest,
            Map<String, Object> metadata
    ) {
        return ProjectRuntimeCallbackReceipt.builder()
                .receiptId(UUID.randomUUID())
                .projectId(projectId)
                .callbackType(callbackType)
                .idempotencyKey(idempotencyKey)
                .payloadDigest(payloadDigest)
                .metadata(metadata == null ? Map.of() : metadata)
                .build();
    }
}

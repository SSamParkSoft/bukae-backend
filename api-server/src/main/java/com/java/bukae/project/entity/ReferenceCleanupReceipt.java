package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "reference_cleanup_receipts", indexes = {
        @Index(name = "idx_reference_cleanup_receipts_deadline", columnList = "cleanup_status, deadline_at")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uk_reference_cleanup_receipts_key",
                columnNames = {"source_id", "work_file_id", "receipt_version"})
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReferenceCleanupReceipt extends BaseTimeEntity {

    @Id
    @Column(name = "receipt_id", nullable = false, columnDefinition = "uuid")
    private UUID receiptId;

    @Column(name = "receipt_version", nullable = false, length = 40)
    private String receiptVersion;

    @Column(name = "source_id", nullable = false, columnDefinition = "uuid")
    private UUID sourceId;

    @Column(name = "work_file_id", nullable = false, length = 200)
    private String workFileId;

    @Enumerated(EnumType.STRING)
    @Column(name = "cleanup_status", nullable = false, length = 30)
    private ReferenceCleanupStatus cleanupStatus;

    @Column(name = "idempotency_key", nullable = false, length = 300)
    private String idempotencyKey;

    @Column(name = "deadline_at", nullable = false)
    private LocalDateTime deadlineAt;

    @Column(name = "recorded_at", nullable = false)
    private LocalDateTime recordedAt;

    @Column(name = "attempt", nullable = false)
    private int attempt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Column(name = "error", columnDefinition = "text")
    private String error;

    public static ReferenceCleanupReceipt received(
            String receiptVersion,
            UUID sourceId,
            String workFileId,
            ReferenceCleanupStatus cleanupStatus,
            String idempotencyKey,
            LocalDateTime deadlineAt,
            LocalDateTime recordedAt,
            int attempt,
            LocalDateTime deletedAt,
            String error
    ) {
        return ReferenceCleanupReceipt.builder()
                .receiptId(UUID.randomUUID())
                .receiptVersion(receiptVersion)
                .sourceId(sourceId)
                .workFileId(workFileId)
                .cleanupStatus(cleanupStatus)
                .idempotencyKey(idempotencyKey)
                .deadlineAt(deadlineAt)
                .recordedAt(recordedAt)
                .attempt(attempt)
                .deletedAt(deletedAt)
                .error(error)
                .build();
    }
}

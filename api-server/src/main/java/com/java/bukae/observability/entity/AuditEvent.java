package com.java.bukae.observability.entity;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "audit_events", indexes = {
        @Index(name = "idx_audit_events_actor_time", columnList = "actor_user_id, occurred_at"),
        @Index(name = "idx_audit_events_name_time", columnList = "event_name, occurred_at"),
        @Index(name = "idx_audit_events_project_time", columnList = "project_id, occurred_at")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AuditEvent {

    @Id
    @Column(name = "audit_event_id", nullable = false, columnDefinition = "uuid")
    private UUID auditEventId;

    @Column(name = "event_name", nullable = false, length = 120)
    private String eventName;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "actor_user_id", columnDefinition = "uuid")
    private UUID actorUserId;

    @Column(name = "actor_role", length = 40)
    private String actorRole;

    @Column(name = "target_user_id", columnDefinition = "uuid")
    private UUID targetUserId;

    @Column(name = "project_id", columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "ip_hash", length = 128)
    private String ipHash;

    @Column(name = "user_agent_hash", length = 128)
    private String userAgentHash;

    @Column(nullable = false, length = 40)
    private String outcome;

    @Column(name = "reason_code", length = 120)
    private String reasonCode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> properties;

    public static AuditEvent create(
            String eventName,
            UUID actorUserId,
            String actorRole,
            UUID targetUserId,
            UUID projectId,
            String traceId,
            String outcome,
            String reasonCode,
            Map<String, Object> properties
    ) {
        LocalDateTime now = LocalDateTime.now();
        return AuditEvent.builder()
                .auditEventId(UUID.randomUUID())
                .eventName(eventName)
                .occurredAt(now)
                .receivedAt(now)
                .actorUserId(actorUserId)
                .actorRole(actorRole)
                .targetUserId(targetUserId)
                .projectId(projectId)
                .traceId(traceId)
                .outcome(outcome)
                .reasonCode(reasonCode)
                .properties(new LinkedHashMap<>(properties == null ? Map.of() : properties))
                .build();
    }
}

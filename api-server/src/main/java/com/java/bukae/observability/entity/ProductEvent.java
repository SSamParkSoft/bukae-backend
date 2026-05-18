package com.java.bukae.observability.entity;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
@Table(name = "product_events", indexes = {
        @Index(name = "idx_product_events_occurred_at", columnList = "occurred_at"),
        @Index(name = "idx_product_events_user_time", columnList = "user_id, occurred_at"),
        @Index(name = "idx_product_events_project_time", columnList = "project_id, occurred_at"),
        @Index(name = "idx_product_events_event_name_time", columnList = "event_name, occurred_at"),
        @Index(name = "idx_product_events_step_time", columnList = "workflow_step, occurred_at")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProductEvent {

    @Id
    @Column(name = "product_event_id", nullable = false, columnDefinition = "uuid")
    private UUID productEventId;

    @Column(name = "event_name", nullable = false, length = 120)
    private String eventName;

    @Column(name = "event_version", nullable = false)
    private Integer eventVersion;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "user_id", columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "project_id", columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "session_id", length = 120)
    private String sessionId;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(nullable = false, length = 40)
    private String source;

    @Column(name = "route_template", length = 200)
    private String routeTemplate;

    @Column(name = "page_path", length = 300)
    private String pagePath;

    @Column(name = "workflow_step", length = 80)
    private String workflowStep;

    @Column(length = 80)
    private String category;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> properties;

    @Enumerated(EnumType.STRING)
    @Column(name = "privacy_classification", nullable = false, length = 40)
    private TelemetryPrivacyClassification privacyClassification;

    @Enumerated(EnumType.STRING)
    @Column(name = "redaction_status", nullable = false, length = 40)
    private TelemetryRedactionStatus redactionStatus;

    public static ProductEvent create(
            String eventName,
            UUID userId,
            UUID projectId,
            String source,
            String workflowStep,
            String category,
            Map<String, Object> properties,
            String traceId
    ) {
        LocalDateTime now = LocalDateTime.now();
        return ProductEvent.builder()
                .productEventId(UUID.randomUUID())
                .eventName(eventName)
                .eventVersion(1)
                .occurredAt(now)
                .receivedAt(now)
                .userId(userId)
                .projectId(projectId)
                .traceId(traceId)
                .source(source)
                .workflowStep(workflowStep)
                .category(category)
                .properties(new LinkedHashMap<>(properties == null ? Map.of() : properties))
                .privacyClassification(TelemetryPrivacyClassification.USER_BEHAVIOR)
                .redactionStatus(TelemetryRedactionStatus.REDACTED)
                .build();
    }
}

package com.java.bukae.project.entity;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "planning_messages", indexes = {
        @Index(name = "idx_planning_messages_session_id", columnList = "planning_session_id"),
        @Index(name = "idx_planning_messages_project_id", columnList = "project_id"),
        @Index(name = "idx_planning_messages_created_at", columnList = "created_at")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PlanningMessage {

    @Id
    @Column(name = "planning_message_id", nullable = false, columnDefinition = "uuid")
    private UUID planningMessageId;

    @Column(name = "planning_session_id", nullable = false, columnDefinition = "uuid")
    private UUID planningSessionId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(nullable = false, length = 20)
    private String role;

    @Column(name = "message_type", nullable = false, length = 50)
    private String messageType;

    @Column(columnDefinition = "TEXT")
    private String content;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public static PlanningMessage create(
            UUID planningSessionId,
            UUID projectId,
            String role,
            String messageType,
            String content,
            Map<String, Object> payload
    ) {
        return PlanningMessage.builder()
                .planningMessageId(UUID.randomUUID())
                .planningSessionId(planningSessionId)
                .projectId(projectId)
                .role(role)
                .messageType(messageType)
                .content(content)
                .payload(payload)
                .build();
    }
}

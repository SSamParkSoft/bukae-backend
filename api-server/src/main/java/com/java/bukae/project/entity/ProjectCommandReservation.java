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

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(
        name = "project_command_reservations",
        indexes = {
                @Index(name = "idx_project_command_reservations_project_id", columnList = "project_id"),
                @Index(name = "idx_project_command_reservations_user_id", columnList = "user_id"),
                @Index(name = "idx_project_command_reservations_command_type", columnList = "command_type")
        },
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_project_command_reservations_command_key", columnNames = "command_key")
        }
)
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProjectCommandReservation extends BaseTimeEntity {

    @Id
    @Column(name = "reservation_id", nullable = false, columnDefinition = "uuid")
    private UUID reservationId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "command_type", nullable = false, length = 80)
    private String commandType;

    @Column(name = "command_key", nullable = false, length = 180, unique = true)
    private String commandKey;

    @Column(name = "payload_digest", nullable = false, length = 64)
    private String payloadDigest;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    public static ProjectCommandReservation reserve(
            UUID projectId,
            UUID userId,
            String commandType,
            String commandKey,
            String payloadDigest,
            LocalDateTime expiresAt
    ) {
        return ProjectCommandReservation.builder()
                .reservationId(UUID.randomUUID())
                .projectId(projectId)
                .userId(userId)
                .commandType(commandType)
                .commandKey(commandKey)
                .payloadDigest(payloadDigest)
                .expiresAt(expiresAt)
                .build();
    }
}

package com.java.bukae.project.entity;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "generation_views")
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class GenerationView {

    @Id
    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "generation_request_id", columnDefinition = "uuid")
    private UUID generationRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "generation_status", length = 50)
    private GenerationStatus generationStatus;

    @Column(name = "guide_url", columnDefinition = "TEXT")
    private String guideUrl;

    @Column(name = "script_url", columnDefinition = "TEXT")
    private String scriptUrl;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "artifact_manifest", columnDefinition = "jsonb")
    private List<Map<String, Object>> artifactManifest;

    @Column(name = "last_error_message", columnDefinition = "TEXT")
    private String lastErrorMessage;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static GenerationView create(UUID projectId) {
        return GenerationView.builder()
                .projectId(projectId)
                .build();
    }

    public void update(
            UUID generationRequestId,
            GenerationStatus generationStatus,
            String guideUrl,
            String scriptUrl,
            List<Map<String, Object>> artifactManifest,
            String lastErrorMessage
    ) {
        this.generationRequestId = generationRequestId;
        this.generationStatus = generationStatus;
        this.guideUrl = guideUrl;
        this.scriptUrl = scriptUrl;
        this.artifactManifest = artifactManifest;
        this.lastErrorMessage = lastErrorMessage;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}

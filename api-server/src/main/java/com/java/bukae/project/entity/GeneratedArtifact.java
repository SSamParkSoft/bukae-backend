package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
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

import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "generated_artifacts", indexes = {
        @Index(name = "idx_generated_artifacts_generation_request_id", columnList = "generation_request_id"),
        @Index(name = "idx_generated_artifacts_project_id", columnList = "project_id"),
        @Index(name = "idx_generated_artifacts_artifact_type", columnList = "artifact_type")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class GeneratedArtifact extends BaseTimeEntity {

    @Id
    @Column(name = "generated_artifact_id", nullable = false, columnDefinition = "uuid")
    private UUID generatedArtifactId;

    @Column(name = "generation_request_id", nullable = false, columnDefinition = "uuid")
    private UUID generationRequestId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Enumerated(EnumType.STRING)
    @Column(name = "artifact_type", nullable = false, length = 50)
    private GeneratedArtifactType artifactType;

    @Column(name = "artifact_version", nullable = false)
    private Integer artifactVersion;

    @Column(name = "storage_key", nullable = false, columnDefinition = "TEXT")
    private String storageKey;

    @Column(name = "public_url", columnDefinition = "TEXT")
    private String publicUrl;

    @Column(name = "content_checksum", length = 128)
    private String contentChecksum;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    public static GeneratedArtifact create(
            UUID generationRequestId,
            UUID projectId,
            GeneratedArtifactType artifactType,
            int artifactVersion,
            String storageKey,
            String publicUrl,
            String contentChecksum,
            Map<String, Object> metadata
    ) {
        return GeneratedArtifact.builder()
                .generatedArtifactId(UUID.randomUUID())
                .generationRequestId(generationRequestId)
                .projectId(projectId)
                .artifactType(artifactType)
                .artifactVersion(artifactVersion)
                .storageKey(storageKey)
                .publicUrl(publicUrl)
                .contentChecksum(contentChecksum)
                .metadata(metadata)
                .build();
    }
}

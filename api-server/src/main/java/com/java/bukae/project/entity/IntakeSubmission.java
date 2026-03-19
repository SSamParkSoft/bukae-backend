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

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "intake_submissions", indexes = {
        @Index(name = "idx_intake_submissions_project_id", columnList = "project_id"),
        @Index(name = "idx_intake_submissions_category", columnList = "category"),
        @Index(name = "idx_intake_submissions_status", columnList = "status")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IntakeSubmission extends BaseTimeEntity {

    @Id
    @Column(name = "intake_submission_id", nullable = false, columnDefinition = "uuid")
    private UUID intakeSubmissionId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ContentCategory category;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private IntakeSubmissionStatus status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_form_payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> rawFormPayload;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "normalized_form_payload", columnDefinition = "jsonb")
    private Map<String, Object> normalizedFormPayload;

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    public static IntakeSubmission create(
            UUID projectId,
            ContentCategory category,
            int versionNo,
            Map<String, Object> rawFormPayload,
            Map<String, Object> normalizedFormPayload
    ) {
        return IntakeSubmission.builder()
                .intakeSubmissionId(UUID.randomUUID())
                .projectId(projectId)
                .category(category)
                .versionNo(versionNo)
                .status(IntakeSubmissionStatus.SUBMITTED)
                .rawFormPayload(rawFormPayload)
                .normalizedFormPayload(normalizedFormPayload)
                .submittedAt(LocalDateTime.now())
                .build();
    }
}

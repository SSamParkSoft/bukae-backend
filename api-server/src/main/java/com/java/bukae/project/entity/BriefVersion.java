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
@Table(name = "brief_versions", indexes = {
        @Index(name = "idx_brief_versions_project_id", columnList = "project_id"),
        @Index(name = "idx_brief_versions_status", columnList = "status"),
        @Index(name = "idx_brief_versions_planning_session_id", columnList = "planning_session_id"),
        @Index(name = "idx_brief_versions_approved_at", columnList = "approved_at")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BriefVersion extends BaseTimeEntity {

    @Id
    @Column(name = "brief_version_id", nullable = false, columnDefinition = "uuid")
    private UUID briefVersionId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "planning_session_id", columnDefinition = "uuid")
    private UUID planningSessionId;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private BriefStatus status;

    @Column(name = "source_type", nullable = false, length = 50)
    private String sourceType;

    @Column(length = 200)
    private String title;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "project_brief", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> projectBrief;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "adaptation_rules", columnDefinition = "jsonb")
    private Map<String, Object> adaptationRules;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "risk_report", columnDefinition = "jsonb")
    private Map<String, Object> riskReport;

    @Column(name = "planning_summary", columnDefinition = "TEXT")
    private String planningSummary;

    @Column(name = "approved_by", columnDefinition = "uuid")
    private UUID approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "superseded_by_brief_version_id", columnDefinition = "uuid")
    private UUID supersededByBriefVersionId;

    public static BriefVersion create(
            UUID projectId,
            UUID planningSessionId,
            int versionNo,
            BriefStatus status,
            String sourceType,
            String title,
            Map<String, Object> projectBrief,
            Map<String, Object> adaptationRules,
            Map<String, Object> riskReport,
            String planningSummary
    ) {
        return BriefVersion.builder()
                .briefVersionId(UUID.randomUUID())
                .projectId(projectId)
                .planningSessionId(planningSessionId)
                .versionNo(versionNo)
                .status(status)
                .sourceType(sourceType)
                .title(title)
                .projectBrief(projectBrief)
                .adaptationRules(adaptationRules)
                .riskReport(riskReport)
                .planningSummary(planningSummary)
                .build();
    }

    public void updateDraft(
            UUID planningSessionId,
            BriefStatus status,
            String title,
            Map<String, Object> projectBrief,
            Map<String, Object> adaptationRules,
            Map<String, Object> riskReport,
            String planningSummary,
            String sourceType
    ) {
        this.planningSessionId = planningSessionId;
        this.status = status;
        this.title = title;
        this.projectBrief = projectBrief;
        this.adaptationRules = adaptationRules;
        this.riskReport = riskReport;
        this.planningSummary = planningSummary;
        this.sourceType = sourceType;
        this.approvedBy = null;
        this.approvedAt = null;
        this.supersededByBriefVersionId = null;
    }

    public void markApproved(UUID approvedBy) {
        this.status = BriefStatus.APPROVED;
        this.approvedBy = approvedBy;
        this.approvedAt = LocalDateTime.now();
        this.supersededByBriefVersionId = null;
    }

    public void markSuperseded(UUID supersededByBriefVersionId) {
        this.status = BriefStatus.SUPERSEDED;
        this.supersededByBriefVersionId = supersededByBriefVersionId;
    }
}

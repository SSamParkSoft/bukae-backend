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

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "brief_views")
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BriefView {

    @Id
    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "brief_version_id", columnDefinition = "uuid")
    private UUID briefVersionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "brief_status", length = 50)
    private BriefStatus briefStatus;

    @Column(name = "brief_title", length = 200)
    private String briefTitle;

    @Column(name = "brief_summary", columnDefinition = "TEXT")
    private String briefSummary;

    @Column(name = "hook_direction", columnDefinition = "TEXT")
    private String hookDirection;

    @Column(name = "target_summary", columnDefinition = "TEXT")
    private String targetSummary;

    @Column(name = "cta_summary", columnDefinition = "TEXT")
    private String ctaSummary;

    @Column(name = "risk_summary", columnDefinition = "TEXT")
    private String riskSummary;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static BriefView create(UUID projectId) {
        return BriefView.builder()
                .projectId(projectId)
                .build();
    }

    public void update(BriefVersion briefVersion) {
        Map<String, Object> brief = briefVersion.getProjectBrief();
        Map<String, Object> riskReport = briefVersion.getRiskReport();
        this.briefVersionId = briefVersion.getBriefVersionId();
        this.briefStatus = briefVersion.getStatus();
        this.briefTitle = briefVersion.getTitle();
        this.briefSummary = briefVersion.getPlanningSummary();
        this.hookDirection = stringValue(brief, "hook_direction");
        this.targetSummary = stringValue(brief, "target_audience");
        this.ctaSummary = stringValue(brief, "cta_direction");
        this.riskSummary = extractRiskSummary(riskReport, brief);
    }

    private String stringValue(Map<String, Object> payload, String key) {
        if (payload == null || payload.get(key) == null) {
            return null;
        }
        String value = payload.get(key).toString().trim();
        return value.isBlank() ? null : value;
    }

    private String extractRiskSummary(Map<String, Object> riskReport, Map<String, Object> brief) {
        if (brief != null && brief.get("risk_memo") instanceof Iterable<?> iterable) {
            StringBuilder builder = new StringBuilder();
            for (Object item : iterable) {
                if (item == null) {
                    continue;
                }
                if (!builder.isEmpty()) {
                    builder.append(" / ");
                }
                builder.append(item.toString());
            }
            if (!builder.isEmpty()) {
                return builder.toString();
            }
        }
        if (riskReport != null && riskReport.get("safe_borrowing_rules") instanceof Iterable<?> iterable) {
            StringBuilder builder = new StringBuilder();
            for (Object item : iterable) {
                if (item == null) {
                    continue;
                }
                if (!builder.isEmpty()) {
                    builder.append(" / ");
                }
                builder.append(item.toString());
            }
            return builder.isEmpty() ? null : builder.toString();
        }
        return null;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}

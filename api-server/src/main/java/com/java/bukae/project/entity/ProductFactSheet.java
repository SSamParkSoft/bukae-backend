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
@Table(name = "product_fact_sheets", indexes = {
        @Index(name = "idx_product_fact_sheets_project_id", columnList = "project_id"),
        @Index(name = "idx_product_fact_sheets_intake_submission_id", columnList = "intake_submission_id")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProductFactSheet extends BaseTimeEntity {

    @Id
    @Column(name = "product_fact_sheet_id", nullable = false, columnDefinition = "uuid")
    private UUID productFactSheetId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "intake_submission_id", nullable = false, columnDefinition = "uuid")
    private UUID intakeSubmissionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ContentCategory category;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fact_sheet_payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> factSheetPayload;

    public static ProductFactSheet create(
            UUID projectId,
            UUID intakeSubmissionId,
            ContentCategory category,
            Map<String, Object> factSheetPayload
    ) {
        return ProductFactSheet.builder()
                .productFactSheetId(UUID.randomUUID())
                .projectId(projectId)
                .intakeSubmissionId(intakeSubmissionId)
                .category(category)
                .factSheetPayload(factSheetPayload)
                .build();
    }
}

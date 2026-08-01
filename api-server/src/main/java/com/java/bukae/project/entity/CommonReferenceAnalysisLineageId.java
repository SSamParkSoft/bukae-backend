package com.java.bukae.project.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

@Embeddable
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class CommonReferenceAnalysisLineageId implements Serializable {

    @Column(name = "common_analysis_id", nullable = false, columnDefinition = "uuid")
    private UUID commonAnalysisId;

    @Column(nullable = false)
    private int ordinal;
}

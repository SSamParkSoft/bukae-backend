package com.java.bukae.project.repository;

import com.java.bukae.project.entity.CommonReferenceAnalysisLineage;
import com.java.bukae.project.entity.CommonReferenceAnalysisLineageId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CommonReferenceAnalysisLineageRepository
        extends JpaRepository<CommonReferenceAnalysisLineage, CommonReferenceAnalysisLineageId> {

    List<CommonReferenceAnalysisLineage> findByIdCommonAnalysisIdOrderByIdOrdinalAsc(UUID commonAnalysisId);
}

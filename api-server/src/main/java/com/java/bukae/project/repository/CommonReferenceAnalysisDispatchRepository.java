package com.java.bukae.project.repository;

import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommonReferenceAnalysisDispatchRepository extends JpaRepository<CommonReferenceAnalysisDispatch, UUID> {

    Optional<CommonReferenceAnalysisDispatch> findByCommonAnalysisId(UUID commonAnalysisId);

    List<CommonReferenceAnalysisDispatch> findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            List<CommonReferenceAnalysisDispatchStatus> statuses, LocalDateTime now);

    List<CommonReferenceAnalysisDispatch> findTop20ByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAsc(
            CommonReferenceAnalysisDispatchStatus status, LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select dispatch from CommonReferenceAnalysisDispatch dispatch where dispatch.dispatchId = :dispatchId")
    Optional<CommonReferenceAnalysisDispatch> findByIdForUpdate(@Param("dispatchId") UUID dispatchId);
}

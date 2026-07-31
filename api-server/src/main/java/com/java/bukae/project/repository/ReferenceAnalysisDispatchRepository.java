package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisDispatchStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReferenceAnalysisDispatchRepository extends JpaRepository<ReferenceAnalysisDispatch, UUID> {

    Optional<ReferenceAnalysisDispatch> findByReferenceAnalysisId(UUID referenceAnalysisId);

    Optional<ReferenceAnalysisDispatch> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    Optional<ReferenceAnalysisDispatch> findByWorkflowId(String workflowId);

    List<ReferenceAnalysisDispatch> findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            List<ReferenceAnalysisDispatchStatus> statuses, LocalDateTime now);

    List<ReferenceAnalysisDispatch> findTop20ByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAsc(
            ReferenceAnalysisDispatchStatus status, LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select dispatch from ReferenceAnalysisDispatch dispatch where dispatch.dispatchId = :dispatchId")
    Optional<ReferenceAnalysisDispatch> findByIdForUpdate(@Param("dispatchId") UUID dispatchId);
}

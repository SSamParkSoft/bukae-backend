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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select dispatch from CommonReferenceAnalysisDispatch dispatch where dispatch.commonAnalysisId = :commonAnalysisId")
    Optional<CommonReferenceAnalysisDispatch> findByCommonAnalysisIdForUpdate(
            @Param("commonAnalysisId") UUID commonAnalysisId);

    List<CommonReferenceAnalysisDispatch> findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            List<CommonReferenceAnalysisDispatchStatus> statuses, LocalDateTime now);

    /**
     * Fetch due rows after applying the contract-lane fence.  The old derived
     * query limits before lane filtering, so a backlog of disabled rows can
     * starve an enabled lane indefinitely.
     */
    @Query("select dispatch from CommonReferenceAnalysisDispatch dispatch, CommonReferenceAnalysis analysis " +
            "where dispatch.commonAnalysisId = analysis.commonAnalysisId " +
            "and analysis.contractVersion in :contractVersions " +
            "and dispatch.status in :statuses and dispatch.nextAttemptAt <= :now " +
            "order by dispatch.createdAt asc")
    List<CommonReferenceAnalysisDispatch> findTop20EligibleByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            @Param("contractVersions") List<String> contractVersions,
            @Param("statuses") List<CommonReferenceAnalysisDispatchStatus> statuses,
            @Param("now") LocalDateTime now,
            org.springframework.data.domain.Pageable pageable);

    @Query("select dispatch from CommonReferenceAnalysisDispatch dispatch, CommonReferenceAnalysis analysis " +
            "where dispatch.commonAnalysisId = analysis.commonAnalysisId " +
            "and analysis.contractVersion in :contractVersions " +
            "and dispatch.status = :status and dispatch.leaseExpiresAt <= :now " +
            "order by dispatch.leaseExpiresAt asc")
    List<CommonReferenceAnalysisDispatch> findTop20ExpiredEligibleByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAsc(
            @Param("contractVersions") List<String> contractVersions,
            @Param("status") CommonReferenceAnalysisDispatchStatus status,
            @Param("now") LocalDateTime now,
            org.springframework.data.domain.Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select dispatch from CommonReferenceAnalysisDispatch dispatch where dispatch.dispatchId = :dispatchId")
    Optional<CommonReferenceAnalysisDispatch> findByIdForUpdate(@Param("dispatchId") UUID dispatchId);
}

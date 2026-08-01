package com.java.bukae.project.repository;

import com.java.bukae.project.entity.HistoryMutationOperation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface HistoryMutationOperationRepository extends JpaRepository<HistoryMutationOperation, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select operation from HistoryMutationOperation operation where operation.userId = :userId and operation.idempotencyKey = :idempotencyKey")
    Optional<HistoryMutationOperation> findForUpdate(
            @Param("userId") UUID userId,
            @Param("idempotencyKey") String idempotencyKey
    );
}

package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceCleanupReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReferenceCleanupReceiptRepository extends JpaRepository<ReferenceCleanupReceipt, UUID> {
    Optional<ReferenceCleanupReceipt> findBySourceIdAndWorkFileIdAndReceiptVersion(
            UUID sourceId, String workFileId, String receiptVersion);
}

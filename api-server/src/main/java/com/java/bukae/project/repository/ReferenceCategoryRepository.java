package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReferenceCategoryRepository extends JpaRepository<ReferenceCategory, UUID> {
    Optional<ReferenceCategory> findByCategoryIdAndUserId(UUID categoryId, UUID userId);

    Optional<ReferenceCategory> findByUserIdAndNormalizedName(UUID userId, String normalizedName);

    List<ReferenceCategory> findAllByUserIdOrderByNameAsc(UUID userId);
}

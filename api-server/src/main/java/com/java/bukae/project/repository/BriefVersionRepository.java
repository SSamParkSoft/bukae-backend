package com.java.bukae.project.repository;

import com.java.bukae.project.entity.BriefVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BriefVersionRepository extends JpaRepository<BriefVersion, UUID> {

    Optional<BriefVersion> findTopByProjectIdOrderByVersionNoDesc(UUID projectId);

    List<BriefVersion> findByProjectIdOrderByVersionNoDesc(UUID projectId);

    Optional<BriefVersion> findByBriefVersionIdAndProjectId(UUID briefVersionId, UUID projectId);
}

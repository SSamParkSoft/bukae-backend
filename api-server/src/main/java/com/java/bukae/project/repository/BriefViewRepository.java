package com.java.bukae.project.repository;

import com.java.bukae.project.entity.BriefView;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface BriefViewRepository extends JpaRepository<BriefView, UUID> {
}

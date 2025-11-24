package com.java.bukae.studio.repository;

import com.java.bukae.studio.entity.StudioJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface StudioJobRepository extends JpaRepository<StudioJob, UUID> {
}

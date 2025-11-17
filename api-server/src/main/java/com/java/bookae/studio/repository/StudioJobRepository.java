package com.java.bookae.studio.repository;

import com.java.bookae.studio.entity.StudioJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface StudioJobRepository extends JpaRepository<StudioJob, UUID> {
}

package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ProjectCommandReservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface ProjectCommandReservationRepository extends JpaRepository<ProjectCommandReservation, UUID> {

    boolean existsByCommandKey(String commandKey);

    Optional<ProjectCommandReservation> findByCommandKey(String commandKey);

    void deleteByCommandKey(String commandKey);

    long deleteByExpiresAtBefore(LocalDateTime cutoff);
}

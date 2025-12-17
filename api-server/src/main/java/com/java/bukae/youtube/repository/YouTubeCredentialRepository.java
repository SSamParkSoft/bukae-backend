package com.java.bukae.youtube.repository;

import com.java.bukae.youtube.entity.YouTubeCredential;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface YouTubeCredentialRepository extends JpaRepository<YouTubeCredential, Long> {
    Optional<YouTubeCredential> findByUserId(UUID userId);
}

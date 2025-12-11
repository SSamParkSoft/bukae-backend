package com.java.bukae.video.repository;

import com.java.bukae.video.entity.VideoCounter;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface VideoCounterRepository extends JpaRepository<VideoCounter, UUID> {

    // [핵심] 비관적 락(쓰기 잠금) 적용
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT vc FROM VideoCounter vc WHERE vc.userId = :userId")
    Optional<VideoCounter> findByUserIdWithLock(@Param("userId") UUID userId);
}
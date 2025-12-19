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

    /**
     * 1. 락 없이 조회 (General Read)
     * - 초기 생성 로직에서 존재 여부를 가볍게 확인할 때 사용합니다.
     * - Spring Data JPA 가 메서드 이름을 분석하여 자동으로 쿼리를 생성합니다.
     */
    Optional<VideoCounter> findByUserId(UUID userId);

    /**
     * 2. 비관적 락을 걸고 조회 (For Update)
     * - 시퀀스 증가 로직에서 동시성 제어를 위해 사용합니다.
     * - 'WithLock' 같은 커스텀 이름은 Spring이 해석 못하므로 @Query가 필수입니다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT vc FROM VideoCounter vc WHERE vc.userId = :userId")
    Optional<VideoCounter> findByUserIdWithLock(@Param("userId") UUID userId);
}
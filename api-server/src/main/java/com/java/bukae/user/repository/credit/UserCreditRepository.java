package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.UserCredit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserCreditRepository extends JpaRepository<UserCredit, UUID> {

    /** 일반 스냅샷 조회. 변경 트랜잭션은 {@link #findByIdForUpdate(UUID)}를 사용합니다. */
    @Override
    Optional<UserCredit> findById(UUID userId);

    @Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query(value = """
            INSERT INTO user_credits (user_id, balance, version, created_at, updated_at)
            VALUES (:userId, 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            ON CONFLICT (user_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("userId") UUID userId);

    /** 지갑 단위 지급/차감 직렬화를 위한 PostgreSQL row lock 조회. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT credit FROM UserCredit credit WHERE credit.userId = :userId")
    Optional<UserCredit> findByIdForUpdate(@Param("userId") UUID userId);
}

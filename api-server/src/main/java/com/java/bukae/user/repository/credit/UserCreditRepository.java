package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.UserCredit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserCreditRepository extends JpaRepository<UserCredit, UUID> {

    /**
     * [비관적 락 조회]
     * 잔액 변경 시 반드시 이 메서드를 사용하여 Lock을 획득해야 합니다.
     * Select ... For Update 쿼리가 실행됩니다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from UserCredit c where c.userId = :userId")
    Optional<UserCredit> findByUserIdWithLock(@Param("userId") UUID userId);

    @Override
    Optional<UserCredit> findById(UUID userId);
}

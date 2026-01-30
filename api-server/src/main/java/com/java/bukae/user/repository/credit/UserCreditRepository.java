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
     * [낙관적 락 적용을 위한 일반 조회]
     * 별도의 DB Lock을 걸지 않고, JPA의 @Version을 활용하여 동시성을 제어합니다.
     * 충돌 발생 시 ObjectOptimisticLockingFailureException이 발생하며,
     * Service 계층의 @Retry를 통해 자동 재시도됩니다.
     */
    @Override
    Optional<UserCredit> findById(UUID userId);
}

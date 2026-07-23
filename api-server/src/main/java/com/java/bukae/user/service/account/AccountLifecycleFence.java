package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class AccountLifecycleFence {
    private final UserRepository userRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public AccountLifecycleFence(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public void lock(UUID userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        entityManager.createNativeQuery(
                        "SELECT pg_advisory_xact_lock(hashtextextended(CAST(:userId AS text), 936))")
                .setParameter("userId", userId)
                .getSingleResult();
    }

    public User lockActive(UUID userId) {
        lock(userId);
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        return user;
    }

    /**
     * Serializes account mutations without taking the user row lock. Credit-period grants
     * legitimately lock subscription/period rows before the wallet; taking the user row here
     * would create a reverse lock order. The advisory fence still coordinates with withdrawal.
     */
    public User requireActiveForAccountMutation(UUID userId) {
        lock(userId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        return user;
    }
}

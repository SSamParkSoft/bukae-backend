package com.java.bukae.user.repository.billing;

import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface BillingPaymentMethodRepository extends JpaRepository<BillingPaymentMethod, UUID> {

    Optional<BillingPaymentMethod> findByUserIdAndProviderAndActiveTrue(UUID userId, String provider);

    Optional<BillingPaymentMethod> findTopByUserIdOrderByRegisteredAtDesc(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT method FROM BillingPaymentMethod method WHERE method.paymentMethodId = :id")
    Optional<BillingPaymentMethod> findByIdForUpdate(@Param("id") UUID paymentMethodId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT method FROM BillingPaymentMethod method "
            + "WHERE method.userId = :userId AND method.provider = :provider AND method.active = true")
    Optional<BillingPaymentMethod> findActiveByUserIdAndProviderForUpdate(
            @Param("userId") UUID userId,
            @Param("provider") String provider);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT method FROM BillingPaymentMethod method WHERE method.checkoutSessionId = :checkoutSessionId")
    Optional<BillingPaymentMethod> findByCheckoutSessionIdForUpdate(
            @Param("checkoutSessionId") UUID checkoutSessionId);
}

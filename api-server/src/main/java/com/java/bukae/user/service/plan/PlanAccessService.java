package com.java.bukae.user.service.plan;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.plan.BetaTrial;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.plan.*;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.plan.PlanOperationRepository;
import com.java.bukae.user.repository.plan.PlanResourceGrantRepository;
import com.java.bukae.user.repository.plan.PlanSubscriptionLockRepository;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PlanAccessService {
    public static final int BETA_ANALYSIS_LIMIT = 2;

    private final PlanOperationRepository operationRepository;
    private final PlanResourceGrantRepository grantRepository;
    private final PlanSubscriptionLockRepository subscriptionLockRepository;
    private final ProGiftGrantRepository giftGrantRepository;
    private final UserRepository userRepository;
    private final AccountLifecycleFence lifecycleFence;
    private final CurrentSubscriptionStateService subscriptionStateService;
    private final Clock applicationClock;

    @Transactional
    public void admit(UUID userId, PlanOperationType type, UUID operationId,
                      PlanResourceType resourceType, UUID resourceId, boolean allowExistingResource) {
        requireAdmissionInput(userId, type, operationId, resourceType, resourceId);
        User user = lifecycleFence.requireActiveForAccountMutation(userId);

        PlanOperation existing = operationRepository.findByOperationId(operationId).orElse(null);
        if (existing != null) {
            requireSameAdmission(existing, userId, type, resourceType, resourceId);
            if (existing.getStatus() == PlanOperationStatus.FAILED) throw conflict();
            return;
        }

        LocalDateTime now = now();
        PlanAccessBasis basis;
        UUID subscriptionId = null;
        UUID giftGrantId = null;
        if (user.hasAdminAccess()) {
            basis = PlanAccessBasis.ADMIN;
        } else {
            AccessContext access = currentAccess(userId, now);
            if (access.subscriptionId() != null) {
                basis = PlanAccessBasis.PRO;
                subscriptionId = access.subscriptionId();
            } else if (access.giftGrantId() != null) {
                basis = PlanAccessBasis.GIFT;
                giftGrantId = access.giftGrantId();
            } else if (allowExistingResource
                    && grantRepository.existsByUserIdAndResourceTypeAndResourceId(userId, resourceType, resourceId)) {
                basis = PlanAccessBasis.RESOURCE_GRANT;
            } else {
                if (type != PlanOperationType.REFERENCE_ANALYSIS
                        || resourceType != PlanResourceType.REFERENCE_ANALYSIS) {
                    throw new BusinessException(ErrorCode.PRO_SUBSCRIPTION_REQUIRED);
                }
                if (!user.isBetaTrialEligible()) throw exhausted();
                BetaTrial trial = trialCounts(userId, true);
                if (trial.available() == 0) throw exhausted();
                basis = PlanAccessBasis.BETA;
            }
        }

        operationRepository.save(PlanOperation.builder()
                .operationId(operationId)
                .userId(userId)
                .operationType(type)
                .resourceType(resourceType)
                .resourceId(resourceId)
                .status(PlanOperationStatus.IN_FLIGHT)
                .accessBasis(basis)
                .subscriptionId(subscriptionId)
                .giftGrantId(giftGrantId)
                .admittedAt(now)
                .build());
        if (subscriptionId != null || giftGrantId != null) {
            grant(userId, resourceType, resourceId, subscriptionId, giftGrantId, now);
        }
    }

    @Transactional
    public void requireAdmitted(UUID userId, UUID operationId) {
        requireIds(userId, operationId);
        lifecycleFence.requireActiveForAccountMutation(userId);
        PlanOperation operation = ownedOperation(userId, operationId, false);
        if (operation.getStatus() == PlanOperationStatus.FAILED) throw conflict();
    }

    @Transactional
    public void complete(UUID userId, UUID operationId) {
        requireIds(userId, operationId);
        lifecycleFence.requireActiveForAccountMutation(userId);
        PlanOperation operation = ownedOperation(userId, operationId, true);
        if (operation.getStatus() == PlanOperationStatus.FAILED) throw conflict();
        operation.succeed(now());
    }

    @Transactional
    public void fail(UUID userId, UUID operationId) {
        requireIds(userId, operationId);
        lifecycleFence.requireActiveForAccountMutation(userId);
        ownedOperation(userId, operationId, true).fail(now());
    }

    @Transactional
    public void recordArtifactUse(UUID userId, PlanResourceType resourceType, UUID resourceId,
                                  PlanOperationType action, String idempotencyKey) {
        requireArtifactInput(userId, resourceType, resourceId, action, idempotencyKey);
        User user = lifecycleFence.requireActiveForAccountMutation(userId);
        LocalDateTime now = now();
        PlanOperation existing = operationRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey).orElse(null);
        if (existing != null) {
            if (existing.getOperationType() != action || existing.getResourceType() != resourceType
                    || !existing.getResourceId().equals(resourceId)) throw conflict();
            if (user.hasAdminAccess()) return;
            AccessContext access = currentAccess(userId, now);
            if (access.subscriptionId() != null) {
                // A key from another entitlement cannot hide use of the current refundable period.
                if (existing.getAccessBasis() != PlanAccessBasis.PRO
                        || !access.subscriptionId().equals(existing.getSubscriptionId())) {
                    throw conflict();
                }
            } else if ((existing.getAccessBasis() != PlanAccessBasis.PRO
                    && existing.getAccessBasis() != PlanAccessBasis.GIFT
                    && existing.getAccessBasis() != PlanAccessBasis.RESOURCE_GRANT)
                    || !grantRepository.existsByUserIdAndResourceTypeAndResourceId(
                            userId, resourceType, resourceId)) {
                throw conflict();
            }
            return;
        }

        PlanAccessBasis basis;
        UUID subscriptionId = null;
        UUID giftGrantId = null;
        if (user.hasAdminAccess()) {
            basis = PlanAccessBasis.ADMIN;
        } else {
            AccessContext access = currentAccess(userId, now);
            if (access.subscriptionId() != null) {
                basis = PlanAccessBasis.PRO;
                subscriptionId = access.subscriptionId();
                grant(userId, resourceType, resourceId, subscriptionId, null, now);
            } else if (access.giftGrantId() != null) {
                basis = PlanAccessBasis.GIFT;
                giftGrantId = access.giftGrantId();
                grant(userId, resourceType, resourceId, null, giftGrantId, now);
            } else if (grantRepository.existsByUserIdAndResourceTypeAndResourceId(userId, resourceType, resourceId)) {
                basis = PlanAccessBasis.RESOURCE_GRANT;
            } else {
                throw new BusinessException(ErrorCode.PRO_SUBSCRIPTION_REQUIRED);
            }
        }

        operationRepository.save(PlanOperation.builder()
                .userId(userId)
                .operationType(action)
                .resourceType(resourceType)
                .resourceId(resourceId)
                .status(PlanOperationStatus.SUCCEEDED)
                .accessBasis(basis)
                .subscriptionId(subscriptionId)
                .giftGrantId(giftGrantId)
                .idempotencyKey(idempotencyKey)
                .admittedAt(now)
                .completedAt(now)
                .build());
    }

    @Transactional(readOnly = true)
    public boolean canUseProResource(UUID userId, PlanResourceType resourceType, UUID resourceId) {
        if (userId == null || resourceType == null || resourceId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (user.hasAdminAccess()) return true;
        if (user.getStatus() != UserStatus.ACTIVE) return false;
        LocalDateTime now = now();
        CurrentSubscriptionState state = subscriptionStateService.state(userId, now);
        if (state == CurrentSubscriptionState.RECOVERY_PENDING) return false;
        return state == CurrentSubscriptionState.PRO
                || giftGrantRepository.findActive(userId, now).isPresent()
                || grantRepository.existsByUserIdAndResourceTypeAndResourceId(userId, resourceType, resourceId);
    }

    @Transactional
    public void inheritProAccess(UUID userId, PlanResourceType sourceType, UUID sourceId,
                                 PlanResourceType targetType, UUID targetId) {
        if (userId == null || sourceType == null || sourceId == null || targetType == null || targetId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        User user = lifecycleFence.requireActiveForAccountMutation(userId);
        if (user.hasAdminAccess()) return;
        PlanResourceGrant source = grantRepository.findByUserIdAndResourceTypeAndResourceId(userId, sourceType, sourceId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PRO_SUBSCRIPTION_REQUIRED));
        grant(userId, targetType, targetId, source.getSourceSubscriptionId(), source.getSourceGiftGrantId(), now());
    }

    @Transactional(readOnly = true)
    public boolean hasRefundDisqualifyingUse(UUID subscriptionId, LocalDateTime paidAt) {
        if (subscriptionId == null || paidAt == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return operationRepository.existsBySubscriptionIdAndAdmittedAtGreaterThanEqual(subscriptionId, paidAt);
    }

    @Transactional(readOnly = true)
    public boolean hasInFlight(UUID userId) {
        if (userId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return operationRepository.existsByUserIdAndStatus(userId, PlanOperationStatus.IN_FLIGHT);
    }

    @Transactional(readOnly = true)
    public BetaTrial trial(UUID userId) {
        if (userId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        boolean eligible = userRepository.findBetaTrialEligible(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        return trialCounts(userId, eligible);
    }

    private AccessContext currentAccess(UUID userId, LocalDateTime now) {
        Subscription subscription = subscriptionLockRepository.findLatestByUserIdForUpdate(userId).orElse(null);
        CurrentSubscriptionState state = subscriptionStateService.state(userId, now);
        if (state == CurrentSubscriptionState.RECOVERY_PENDING) {
            throw new BusinessException(ErrorCode.PLAN_ACCESS_PENDING);
        }
        if (state == CurrentSubscriptionState.PRO) {
            if (subscription == null) throw new BusinessException(ErrorCode.SYSTEM_ERROR);
            return new AccessContext(subscription.getSubscriptionId(), null);
        }
        UUID giftGrantId = giftGrantRepository.findActive(userId, now).map(ProGiftGrant::getId).orElse(null);
        return new AccessContext(null, giftGrantId);
    }

    private PlanOperation ownedOperation(UUID userId, UUID operationId, boolean lock) {
        PlanOperation operation = (lock
                ? operationRepository.findByOperationIdForUpdate(operationId)
                : operationRepository.findByOperationId(operationId))
                .orElseThrow(() -> conflict());
        if (!operation.getUserId().equals(userId)) throw conflict();
        return operation;
    }

    private void requireSameAdmission(PlanOperation operation, UUID userId, PlanOperationType type,
                                      PlanResourceType resourceType, UUID resourceId) {
        if (!operation.getUserId().equals(userId) || operation.getOperationType() != type
                || operation.getResourceType() != resourceType || !operation.getResourceId().equals(resourceId)
                || operation.getIdempotencyKey() != null) throw conflict();
    }

    private void grant(UUID userId, PlanResourceType resourceType, UUID resourceId,
                       UUID subscriptionId, UUID giftGrantId, LocalDateTime grantedAt) {
        if (grantRepository.existsByUserIdAndResourceTypeAndResourceId(userId, resourceType, resourceId)) return;
        grantRepository.save(PlanResourceGrant.builder()
                .userId(userId)
                .resourceType(resourceType)
                .resourceId(resourceId)
                .sourceSubscriptionId(subscriptionId)
                .sourceGiftGrantId(giftGrantId)
                .grantedAt(grantedAt)
                .build());
    }

    private BetaTrial trialCounts(UUID userId, boolean eligible) {
        long successful = operationRepository.countByUserIdAndAccessBasisAndOperationTypeAndStatus(
                userId, PlanAccessBasis.BETA, PlanOperationType.REFERENCE_ANALYSIS, PlanOperationStatus.SUCCEEDED);
        long inFlight = operationRepository.countByUserIdAndAccessBasisAndOperationTypeAndStatus(
                userId, PlanAccessBasis.BETA, PlanOperationType.REFERENCE_ANALYSIS, PlanOperationStatus.IN_FLIGHT);
        long available = eligible ? Math.max(0, BETA_ANALYSIS_LIMIT - successful - inFlight) : 0;
        return new BetaTrial(BETA_ANALYSIS_LIMIT, successful, inFlight, available);
    }

    private void requireAdmissionInput(UUID userId, PlanOperationType type, UUID operationId,
                                       PlanResourceType resourceType, UUID resourceId) {
        if (userId == null || type == null || operationId == null || resourceType == null || resourceId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }

    private void requireArtifactInput(UUID userId, PlanResourceType resourceType, UUID resourceId,
                                      PlanOperationType action, String idempotencyKey) {
        if (userId == null || resourceType == null || resourceId == null || idempotencyKey == null
                || idempotencyKey.isBlank() || idempotencyKey.length() > 200
                || (action != PlanOperationType.PROMPT_COPY && action != PlanOperationType.PDF_DOWNLOAD)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }

    private void requireIds(UUID userId, UUID operationId) {
        if (userId == null || operationId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private BusinessException exhausted() {
        return new BusinessException(ErrorCode.BETA_TRIAL_EXHAUSTED);
    }

    private BusinessException conflict() {
        return new BusinessException(ErrorCode.PLAN_OPERATION_CONFLICT);
    }

    private record AccessContext(UUID subscriptionId, UUID giftGrantId) {
    }
}

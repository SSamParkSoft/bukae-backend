package com.java.bukae.user.service.credit;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.CreditProperties;
import com.java.bukae.user.dto.credit.CreditResponse;
import com.java.bukae.user.entity.credit.CreditHistory;
import com.java.bukae.user.entity.credit.CreditStatus;
import com.java.bukae.user.entity.credit.CreditType;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import io.github.resilience4j.retry.annotation.Retry;

/**
 * <h2>[크레딧 도메인 서비스]</h2>
 * <p>
 * 자금의 흐름을 제어하는 핵심 서비스입니다.<br>
 * <b>동시성 제어 정책:</b> 낙관적 락(Optimistic Lock) + 자동 재시도(Retry) 패턴을 사용합니다.<br>
 * - 충돌 확률이 낮은 환경에서 성능 최적화를 위해 DB Lock 대신 버전 관리를 사용합니다.<br>
 * - 충돌 발생 시 {@code @Retry} 어노테이션에 의해 자동으로 트랜잭션을 재시도합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreditService {

        private final UserCreditRepository userCreditRepository;
        private final CreditHistoryRepository creditHistoryRepository;
        private final CreditProperties creditProperties;
        private final CreditCostPolicy creditCostPolicy;

        // [Safety] 단일 트랜잭션 최대 허용 금액 (실수 방지용, 100만)
        private static final long MAX_TRANSACTION_LIMIT = 1_000_000L;

        /**
         * [크레딧 차감]
         * 영상 생성 등 서비스 사용 시 호출됩니다.
         *
         * <p>
         * <b>동시성 처리:</b> 낙관적 락 충돌 시 'creditTransaction' 정책에 따라 최대 3회 재시도합니다.
         * </p>
         *
         * @param userId      사용자 ID (NotNull)
         * @param amount      차감할 금액 (Positive, <= MAX_LIMIT)
         * @param description 사용 사유 (NotNull)
         * @param referenceId 관련 Job ID (Nullable)
         * @return 잔액 차감 후 생성된 히스토리 ID
         */
        @Transactional
        @Retry(name = "creditTransaction")
        public Long deductCredit(UUID userId, Long amount, String description, UUID referenceId) {
                validateTransactionInput(userId, amount, description);

                // 1. [Optimistic Lock] 지갑 조회 (DB Lock 없음)
                // - 지갑이 없으면 초기화 (주의: 초기화 시점에도 충돌 가능성 있으나 Retry로 커버됨)
                UserCredit wallet = userCreditRepository.findById(userId)
                                .orElseGet(() -> grantInitialCredit(userId));

                // 2. [Snapshot] 변경 전 잔액 (디버깅 및 검증용)
                long beforeBalance = wallet.getBalance();

                // 3. [Audit] 히스토리 기록 (선 기록 -> 후 반영 원칙)
                CreditHistory history = creditHistoryRepository.save(CreditHistory.builder()
                                .userId(userId)
                                .type(CreditType.USE)
                                .status(CreditStatus.SUCCESS)
                                .amount(-amount) // 차감은 음수로 기록
                                .balanceSnapshot(beforeBalance - amount) // 예상되는 최종 잔액
                                .description(description)
                                .referenceId(referenceId)
                                .build());

                // 4. [Update] 잔액 반영 (JPA Dirty Checking)
                // - 트랜잭션 커밋 시점에 Version 체크 수행
                // - 다른 트랜잭션이 먼저 커밋했다면 ObjectOptimisticLockingFailureException 발생 -> Retry
                try {
                        wallet.removeBalance(amount, history.getId());
                } catch (BusinessException e) {
                        log.error("[Credit] 잔액 부족으로 차감 실패 - User: {}, Req: {}, Cur: {}",
                                        userId, amount, beforeBalance);
                        throw e; // 잔액 부족은 재시도 대상이 아님 (즉시 실패)
                }

                log.info("[Credit] 차감 완료 - User: {}, Amt: -{}, Bal: {} (Ref: {})",
                                userId, amount, wallet.getBalance(), referenceId);

                return history.getId();
        }

        /**
         * [크레딧 충전/지급]
         * 결제 완료 또는 이벤트 보상 지급 시 호출됩니다.
         *
         * <p>
         * <b>동시성 처리:</b> 낙관적 락 충돌 시 'creditTransaction' 정책에 따라 최대 3회 재시도합니다.
         * </p>
         *
         * @param userId      사용자 ID (NotNull)
         * @param amount      충전할 금액 (Positive)
         * @param type        충전 유형 (CHARGE, EVENT, ADMIN 등)
         * @param description 상세 내용
         * @param referenceId 관련 결제 ID 등
         */
        @Transactional
        @Retry(name = "creditTransaction")
        public Long addCredit(UUID userId, Long amount, CreditType type, String description, UUID referenceId) {
                validateTransactionInput(userId, amount, description);

                if (type == null) {
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
                }

                // 1. [Optimistic Lock] 지갑 조회
                UserCredit wallet = userCreditRepository.findById(userId)
                                .orElseGet(() -> createInitialWallet(userId));

                long beforeBalance = wallet.getBalance();
                long newBalance = beforeBalance + amount;

                // 2. [Audit] 히스토리 기록
                CreditHistory history = creditHistoryRepository.save(CreditHistory.builder()
                                .userId(userId)
                                .type(type)
                                .status(CreditStatus.SUCCESS)
                                .amount(amount)
                                .balanceSnapshot(newBalance)
                                .description(description)
                                .referenceId(referenceId)
                                .build());

                // 3. [Update] 잔액 반영
                wallet.addBalance(amount, history.getId());

                log.info("[Credit] 충전 완료 ({}) - User: {}, Amt: +{}, Bal: {} (Ref: {})",
                                type, userId, amount, newBalance, referenceId);

                return history.getId();
        }

        /**
         * [크레딧 환불]
         * 작업 실패 등으로 인해 차감했던 크레딧을 원복합니다.
         *
         * <p>
         * <b>동시성 처리:</b> 낙관적 락 충돌 시 재시도합니다.
         * </p>
         * <p>
         * <b>멱등성 보장:</b> 이미 환불된 건(동일 referenceId로 REFUND 내역 존재)은 무시합니다.
         * </p>
         *
         * @param jobId 환불할 대상 작업(Job) ID
         * @return 환불 내역 ID (환불할 내역이 없거나 이미 처리된 경우 null 반환)
         */
        @Transactional
        @Retry(name = "creditTransaction")
        public Long refundCredit(UUID jobId) {
                if (jobId == null)
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);

                try {
                        // 1. [Idempotency] 이미 환불된 건인지 중복 체크
                        // - RabbitMQ 재전송 등으로 인한 중복 호출 방어
                        boolean alreadyRefunded = creditHistoryRepository.existsByReferenceIdAndType(jobId,
                                        CreditType.REFUND);
                        if (alreadyRefunded) {
                                log.warn("[Credit-Refund] 이미 환불 처리된 건입니다. (Job: {})", jobId);
                                return null;
                        }

                        // 2. 원본 사용 내역 조회
                        CreditHistory useHistory = creditHistoryRepository
                                        .findByReferenceIdAndType(jobId, CreditType.USE)
                                        .orElse(null);

                        if (useHistory == null) {
                                log.warn("[Credit-Refund] 환불 대상(차감 이력)을 찾을 수 없습니다. (Job: {})", jobId);
                                return null;
                        }

                        long refundAmount = Math.abs(useHistory.getAmount()); // 사용액의 절대값

                        log.info("[Credit-Refund] 환불 진행 - Job: {}, Amount: {}, User: {}",
                                        jobId, refundAmount, useHistory.getUserId());

                        // 3. 환불 처리 (addCredit 호출)
                        // - 내부적으로 낙관적 락을 통해 잔액 갱신의 정합성을 보장합니다.
                        return addCredit(
                                        useHistory.getUserId(),
                                        refundAmount,
                                        CreditType.REFUND,
                                        "작업 실패로 인한 환불 (" + jobId + ")",
                                        jobId);

                } catch (Exception e) {
                        log.error("[Credit-Refund] 환불 처리 중 예기치 않은 오류 발생 - Job: {}", jobId, e);
                        // 비즈니스 예외는 던져서 트랜잭션 롤백 유도 (단, 멱등성 체크 통과 후의 에러는 심각한 상황)
                        throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR);
                }
        }

        @Transactional
        @Retry(name = "creditTransaction")
        public Long refundCreditAmount(UUID userId, Long amount, String description, UUID referenceId) {
                validateTransactionInput(userId, amount, description);
                if (referenceId == null) {
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
                }
                if (creditHistoryRepository.existsByReferenceIdAndType(referenceId, CreditType.REFUND)) {
                        log.warn("[Credit-Refund] 이미 부분 환불 처리된 건입니다. (Ref: {})", referenceId);
                        return null;
                }
                return addCredit(userId, amount, CreditType.REFUND, description, referenceId);
        }

        /**
         * [현업 실무급 검증 로직]
         * - 필수값 체크 (Spring Assert 대신 BusinessException 활용)
         * - 비즈니스 리밋 체크 (이상 거래 방지)
         */
        private void validateTransactionInput(UUID userId, Long amount, String description) {
                if (userId == null)
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
                if (description == null || description.isEmpty())
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
                if (amount == null)
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);

                if (amount <= 0) {
                        throw new BusinessException(ErrorCode.INVALID_CREDIT_AMOUNT);
                }

                if (amount > MAX_TRANSACTION_LIMIT) {
                        log.warn("[Credit] 이상 거래 의심 (한도 초과 시도) - User: {}, Amt: {}", userId, amount);
                        throw new BusinessException(ErrorCode.CREDIT_LIMIT_EXCEEDED);
                }
        }

        /**
         * 유저 최초 지갑 생성 (방어 코드)
         */
        private UserCredit createInitialWallet(UUID userId) {
                log.warn("[Credit] 지갑 없음 - 신규 생성 (User: {})", userId);
                return userCreditRepository.save(UserCredit.builder()
                                .userId(userId)
                                .balance(0L)
                                .build());
        }

        private UserCredit grantInitialCredit(UUID userId) {
                UserCredit wallet = createInitialWallet(userId);
                CreditHistory history = creditHistoryRepository.save(CreditHistory.builder()
                                .userId(userId)
                                .type(CreditType.EVENT)
                                .status(CreditStatus.SUCCESS)
                                .amount(creditProperties.initialGrant())
                                .balanceSnapshot(creditProperties.initialGrant())
                                .description("MVP initial credit grant")
                                .referenceId(null)
                                .build());
                wallet.addBalance(creditProperties.initialGrant(), history.getId());
                log.info("[Credit] MVP 초기 크레딧 지급 - User: {}, Amt: +{}", userId, creditProperties.initialGrant());
                return wallet;
        }

        /**
         * [조회] 현재 보유 크레딧 조회
         * - 단순 조회의 경우 Pessimistic Lock을 걸지 않고 스냅샷을 읽습니다.
         */
        @Transactional(readOnly = true)
        public Long getBalance(UUID userId) {
                if (userId == null)
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);

                return userCreditRepository.findById(userId)
                                .map(UserCredit::getBalance)
                                .orElse(0L);
        }

        @Transactional
        @Retry(name = "creditTransaction")
        public CreditResponse getSummary(UUID userId) {
                if (userId == null) {
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
                }

                UserCredit wallet = userCreditRepository.findById(userId)
                                .orElseGet(() -> grantInitialCredit(userId));

                return CreditResponse.builder()
                                .balance(wallet.getBalance())
                                .planName(creditProperties.planName())
                                .planTotal(creditProperties.planTotal())
                                .tiers(List.of(
                                                tierResponse(CreditTier.ONE_MINUTE),
                                                tierResponse(CreditTier.TWO_MINUTE),
                                                tierResponse(CreditTier.THREE_MINUTE)
                                ))
                                .build();
        }

        private CreditResponse.CreditTierResponse tierResponse(CreditTier tier) {
                return new CreditResponse.CreditTierResponse(
                                tier.name(),
                                tier.maxDurationSec(),
                                creditCostPolicy.analysisCost(tier),
                                creditCostPolicy.generationCost(tier)
                );
        }

        /**
         * [조회] 크레딧 변동 내역 조회
         * - 대용량 데이터 최적화를 위해 기간(startDate) 조건을 필수로 사용하여 COUNT 쿼리 범위를 제한합니다.
         * - Index: (user_id, created_at DESC) 활용
         */
        @Transactional(readOnly = true)
        public Page<CreditHistory> getHistory(UUID userId, Pageable pageable, LocalDateTime from) {
                if (userId == null)
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);

                // 기본 조회 기간: 요청이 없으면 최근 3개월 (대용량 Count 방지)
                if (from == null) {
                        from = LocalDateTime.now().minusMonths(3);
                }

                return creditHistoryRepository.findByUserIdAndCreatedAtAfter(userId, from, pageable);
        }
}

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
import java.util.UUID;

import io.github.resilience4j.retry.annotation.Retry;

/**
 * <h2>[크레딧 도메인 서비스]</h2>
 * <p>
 * 자금의 흐름을 제어하는 핵심 서비스입니다.<br>
 * <b>동시성 제어 정책:</b> 지갑 변경은 비관적 row lock으로 직렬화하고 {@code @Version}을 안전장치로 유지합니다.<br>
 * 기존 충전·환불 경로의 충돌은 {@code @Retry} 정책으로도 보호합니다.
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
        private final BetaCreditGrantService betaCreditGrantService;
        private final CreditLedgerService creditLedgerService;

        // [Safety] 단일 트랜잭션 최대 허용 금액 (실수 방지용, 100만)
        private static final long MAX_TRANSACTION_LIMIT = 1_000_000L;

        /**
         * [크레딧 차감]
         * 영상 생성 등 서비스 사용 시 호출됩니다.
         *
         * <p>
         * <b>동시성 처리:</b> Beta 지급 확인과 함께 지갑 row lock을 획득한 뒤 차감합니다.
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
                if (referenceId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
                creditLedgerService.reserve(userId, amount, "reservation:" + referenceId, referenceId, description);
                return null;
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
                creditLedgerService.releaseSystemFailure(jobId);
                return null;
        }

        @Transactional
        @Retry(name = "creditTransaction")
        public Long refundCreditAmount(UUID userId, Long amount, String description, UUID referenceId) {
                validateTransactionInput(userId, amount, description);
                if (referenceId == null) {
                        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
                }
                creditLedgerService.releaseAmount(referenceId, amount);
                return null;
        }

        public void commitCredit(UUID referenceId) { creditLedgerService.commit(referenceId); }

        public void settleCredit(UUID referenceId, long committedAmount) {
                creditLedgerService.settle(referenceId, committedAmount);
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

                UserCredit wallet = betaCreditGrantService.ensureGranted(userId);

                return CreditResponse.builder()
                                .balance(wallet.getBalance())
                                .planName(creditProperties.planName())
                                .build();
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

package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import com.java.bukae.user.service.payment.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TopUpPurchaseTransactionService {
    private final TopUpPurchaseRepository purchaseRepository;
    private final CreditEventRepository eventRepository;
    private final CreditLedgerService creditLedgerService;

    @Transactional
    public CreditEvent settle(UUID purchaseId, String paymentReference, PaymentSnapshot payment, LocalDateTime now) {
        TopUpPurchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        validatePayment(purchase, paymentReference, payment, PaymentStatus.PAID);
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUNDED || purchase.getStatus() == TopUpPurchaseStatus.FAILED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        CreditEvent event = creditLedgerService.grantTopUp(
                purchase.getUserId(), purchaseId, purchase.getCreditAmount(), now);
        purchase.markPaid(now);
        return event;
    }

    @Transactional
    public CreditEvent refund(UUID purchaseId, String paymentReference, PaymentSnapshot payment, LocalDateTime now) {
        TopUpPurchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        validatePayment(purchase, paymentReference, payment, PaymentStatus.REFUNDED);
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUNDED) {
            return eventRepository.findByIdempotencyKey("topup-refund:v1:" + purchaseId).orElseThrow();
        }
        if (purchase.getStatus() != TopUpPurchaseStatus.PAID) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        CreditEvent event = creditLedgerService.refundUnusedTopUp(purchase.getUserId(), purchaseId, now);
        purchase.markRefunded(now);
        return event;
    }

    @Transactional
    public TopUpPurchase fail(UUID purchaseId, String paymentReference, PaymentSnapshot payment) {
        TopUpPurchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        validatePayment(purchase, paymentReference, payment, PaymentStatus.FAILED);
        if (purchase.getStatus() == TopUpPurchaseStatus.FAILED) return purchase;
        if (purchase.getStatus() != TopUpPurchaseStatus.CREATED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        purchase.markFailed();
        return purchase;
    }

    private void validatePayment(TopUpPurchase purchase, String reference, PaymentSnapshot payment,
                                 PaymentStatus expectedStatus) {
        if (reference == null || !reference.equals(purchase.getPaymentReference())
                || payment == null || payment.status() != expectedStatus
                || payment.amount() != purchase.getPriceKrw() || !"KRW".equals(payment.currency())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }
}

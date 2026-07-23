package com.java.bukae.user.service.payment;

import java.util.List;

public record TossPaymentResponse(
        String paymentKey,
        String orderId,
        String status,
        long totalAmount,
        String currency,
        String approvedAt,
        Long balanceAmount,
        Receipt receipt,
        List<Cancel> cancels
) {
    public TossPaymentResponse(
            String paymentKey, String orderId, String status, long totalAmount,
            String currency, String approvedAt, Receipt receipt) {
        this(paymentKey, orderId, status, totalAmount, currency, approvedAt, null, receipt, List.of());
    }

    public TossPaymentResponse {
        cancels = cancels == null ? List.of() : List.copyOf(cancels);
    }

    public String receiptUrl() {
        return receipt == null ? null : receipt.url();
    }

    public long canceledAmount() {
        return cancels.stream().mapToLong(Cancel::cancelAmount).sum();
    }

    public record Receipt(String url) {
    }

    public record Cancel(
            String transactionKey,
            long cancelAmount,
            String cancelReason,
            String canceledAt,
            String cancelStatus
    ) {
    }
}

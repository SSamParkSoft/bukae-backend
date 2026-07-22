package com.java.bukae.user.service.payment;

public record TossPaymentResponse(
        String paymentKey,
        String orderId,
        String status,
        long totalAmount,
        String currency,
        String approvedAt,
        Receipt receipt
) {
    public String receiptUrl() {
        return receipt == null ? null : receipt.url();
    }

    public record Receipt(String url) {
    }
}

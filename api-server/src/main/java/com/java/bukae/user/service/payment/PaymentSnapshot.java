package com.java.bukae.user.service.payment;

public record PaymentSnapshot(PaymentStatus status, long amount, String currency) {
}

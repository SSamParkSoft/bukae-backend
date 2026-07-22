package com.java.bukae.user.entity.billing;

public enum BillingCheckoutStatus {
    CREATED,
    AUTHENTICATED,
    CONFIRMING,
    PAID,
    FAILED,
    REVIEW_REQUIRED,
    EXPIRED
}

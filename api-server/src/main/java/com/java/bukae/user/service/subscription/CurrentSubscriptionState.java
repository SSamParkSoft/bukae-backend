package com.java.bukae.user.service.subscription;

/** Current subscription access, including unresolved payment processing. */
public enum CurrentSubscriptionState {
    BETA,
    PRO,
    RECOVERY_PENDING
}

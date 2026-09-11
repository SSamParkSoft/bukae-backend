package com.java.bukae.user.entity.billing;

public enum BillingProductCode {
    PRO_MONTHLY,
    PRO_SIX_MONTH,
    TOP_UP_7000,
    SERVICE_PASS_7000;

    public boolean isTopUpProduct() {
        return this == TOP_UP_7000 || this == SERVICE_PASS_7000;
    }
}

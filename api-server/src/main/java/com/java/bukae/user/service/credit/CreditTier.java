package com.java.bukae.user.service.credit;

public enum CreditTier {
    ONE_MINUTE(60),
    TWO_MINUTE(120),
    THREE_MINUTE(180);

    private final int maxDurationSec;

    CreditTier(int maxDurationSec) {
        this.maxDurationSec = maxDurationSec;
    }

    public int maxDurationSec() {
        return maxDurationSec;
    }
}

package com.java.bukae.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.billing")
public record BillingProperties(
        boolean purchaseEnabled,
        String paymentAdapter
) {
    public BillingProperties {
        if (paymentAdapter == null || paymentAdapter.isBlank()) {
            paymentAdapter = "disabled";
        }
    }

    public boolean tossEnabled() {
        return purchaseEnabled && "toss".equalsIgnoreCase(paymentAdapter);
    }

    public boolean tossAdapterSelected() {
        return "toss".equalsIgnoreCase(paymentAdapter);
    }
}

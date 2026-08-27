package com.java.bukae.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "app.billing")
public record BillingProperties(
        boolean purchaseEnabled,
        String paymentAdapter,
        boolean renewalReconciliationEnabled,
        String renewalReconciliationTargetOrderId,
        int renewalReconciliationMaxAttempts
) {
    public BillingProperties(boolean purchaseEnabled, String paymentAdapter) {
        this(purchaseEnabled, paymentAdapter, false, "", 1);
    }

    @ConstructorBinding
    public BillingProperties(
            boolean purchaseEnabled,
            String paymentAdapter,
            boolean renewalReconciliationEnabled,
            String renewalReconciliationTargetOrderId,
            int renewalReconciliationMaxAttempts
    ) {
        if (paymentAdapter == null || paymentAdapter.isBlank()) {
            paymentAdapter = "disabled";
        }
        if (renewalReconciliationTargetOrderId == null) {
            renewalReconciliationTargetOrderId = "";
        }
        if (renewalReconciliationMaxAttempts < 1) {
            renewalReconciliationMaxAttempts = 1;
        }
        this.purchaseEnabled = purchaseEnabled;
        this.paymentAdapter = paymentAdapter;
        this.renewalReconciliationEnabled = renewalReconciliationEnabled;
        this.renewalReconciliationTargetOrderId = renewalReconciliationTargetOrderId;
        this.renewalReconciliationMaxAttempts = renewalReconciliationMaxAttempts;
    }

    public boolean tossEnabled() {
        return purchaseEnabled && "toss".equalsIgnoreCase(paymentAdapter);
    }

    public boolean tossAdapterSelected() {
        return "toss".equalsIgnoreCase(paymentAdapter);
    }
}

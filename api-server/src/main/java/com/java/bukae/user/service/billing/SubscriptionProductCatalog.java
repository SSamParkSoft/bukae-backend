package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.billing.BillingProductCode;
import org.springframework.stereotype.Component;

@Component
public class SubscriptionProductCatalog {
    private static final String VERSION = "unlimited-v1";
    private static final ProProduct PRO_MONTHLY = new ProProduct(15_900L, 1);
    private static final ProProduct PRO_SIX_MONTH = new ProProduct(59_400L, 6);

    public String version() {
        return VERSION;
    }

    public ProProduct proMonthly() {
        return PRO_MONTHLY;
    }

    public ProProduct proSixMonth() {
        return PRO_SIX_MONTH;
    }

    public long priceKrw(BillingProductCode productCode) {
        return product(productCode).priceKrw();
    }

    public ProProduct product(BillingProductCode productCode) {
        return switch (productCode) {
            case PRO_MONTHLY -> PRO_MONTHLY;
            case PRO_SIX_MONTH -> PRO_SIX_MONTH;
        };
    }

    public record ProProduct(long priceKrw, int termMonths) {
    }
}

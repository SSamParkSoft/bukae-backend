package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.billing.BillingProductCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionProductCatalogTest {
    private final SubscriptionProductCatalog catalog = new SubscriptionProductCatalog();

    @Test
    void exposesUnlimitedProducts() {
        assertThat(catalog.version()).isEqualTo("unlimited-v1");
        assertThat(catalog.proMonthly()).isEqualTo(new SubscriptionProductCatalog.ProProduct(15_900L, 1));
        assertThat(catalog.proSixMonth()).isEqualTo(new SubscriptionProductCatalog.ProProduct(59_400L, 6));
        assertThat(catalog.priceKrw(BillingProductCode.PRO_MONTHLY)).isEqualTo(15_900L);
        assertThat(catalog.priceKrw(BillingProductCode.PRO_SIX_MONTH)).isEqualTo(59_400L);
    }
}

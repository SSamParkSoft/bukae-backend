package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.billing.BillingProductCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TossBillingProductCatalogTest {

    @Test
    void approvedProducts_haveAuthoritativePricesAndCreditAmounts() {
        CreditPolicyCatalogV1 catalog = new CreditPolicyCatalogV1();

        assertThat(catalog.priceKrw(BillingProductCode.PRO_MONTHLY)).isEqualTo(15_900L);
        assertThat(catalog.credits(BillingProductCode.PRO_MONTHLY)).isEqualTo(7_000L);
        assertThat(catalog.priceKrw(BillingProductCode.PRO_SIX_MONTH)).isEqualTo(59_400L);
        assertThat(catalog.credits(BillingProductCode.PRO_SIX_MONTH)).isEqualTo(7_000L);
        assertThat(catalog.priceKrw(BillingProductCode.TOP_UP_7000)).isEqualTo(9_900L);
        assertThat(catalog.credits(BillingProductCode.TOP_UP_7000)).isEqualTo(7_000L);
        assertThat(catalog.priceKrw(BillingProductCode.SERVICE_PASS_7000)).isEqualTo(9_900L);
        assertThat(catalog.credits(BillingProductCode.SERVICE_PASS_7000)).isEqualTo(7_000L);
    }
}

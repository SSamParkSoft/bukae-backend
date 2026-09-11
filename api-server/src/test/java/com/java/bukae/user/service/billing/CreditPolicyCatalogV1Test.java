package com.java.bukae.user.service.billing;

import org.junit.jupiter.api.Test;

import java.time.Period;

import static org.assertj.core.api.Assertions.assertThat;

class CreditPolicyCatalogV1Test {

    private final CreditPolicyCatalogV1 catalog = new CreditPolicyCatalogV1();

    @Test
    void catalog_shouldExposeCurrentV1PlanAndTopUpPolicies() {
        assertThat(catalog.version()).isEqualTo("v1");
        assertThat(catalog.beta().initialCredits()).isEqualTo(1_000L);

        assertThat(catalog.proMonthly().priceKrw()).isEqualTo(15_900L);
        assertThat(catalog.proMonthly().monthlyCredits()).isEqualTo(7_000L);
        assertThat(catalog.proMonthly().termMonths()).isEqualTo(1);
        assertThat(catalog.proMonthly().periodCount()).isEqualTo(1);
        assertThat(catalog.proMonthly().refundPerPeriodKrw()).isEqualTo(15_900L);
        assertThat(catalog.proMonthly().creditValidity()).isEqualTo(Period.ofMonths(1));

        assertThat(catalog.proSixMonth().priceKrw()).isEqualTo(59_400L);
        assertThat(catalog.proSixMonth().monthlyCredits()).isEqualTo(7_000L);
        assertThat(catalog.proSixMonth().termMonths()).isEqualTo(6);
        assertThat(catalog.proSixMonth().periodCount()).isEqualTo(6);
        assertThat(catalog.proSixMonth().refundPerPeriodKrw()).isEqualTo(9_900L);
        assertThat(catalog.proSixMonth().creditValidity()).isEqualTo(Period.ofMonths(1));

        assertThat(catalog.topUp().priceKrw()).isEqualTo(9_900L);
        assertThat(catalog.topUp().credits()).isEqualTo(7_000L);
        assertThat(catalog.topUp().creditValidity()).isEqualTo(Period.ofMonths(1));
        assertThat(catalog.priceKrw(com.java.bukae.user.entity.billing.BillingProductCode.SERVICE_PASS_7000))
                .isEqualTo(9_900L);
        assertThat(catalog.credits(com.java.bukae.user.entity.billing.BillingProductCode.SERVICE_PASS_7000))
                .isEqualTo(7_000L);
    }
}

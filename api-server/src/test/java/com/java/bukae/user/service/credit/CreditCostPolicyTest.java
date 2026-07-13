package com.java.bukae.user.service.credit;

import com.java.bukae.user.config.CreditProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CreditCostPolicyTest {

    private CreditCostPolicy policy;

    @BeforeEach
    void setUp() {
        CreditProperties properties = new CreditProperties(
                3_000L,
                300L,
                400L,
                350L,
                500L,
                400L,
                600L,
                "beta");
        policy = new CreditCostPolicy(properties);
    }

    @Test
    void tierAndCosts_shouldFollowConfirmedDurationBoundaries() {
        assertTierAndCosts(60D, CreditTier.ONE_MINUTE, 300L, 400L);
        assertTierAndCosts(61D, CreditTier.TWO_MINUTE, 350L, 500L);
        assertTierAndCosts(120D, CreditTier.TWO_MINUTE, 350L, 500L);
        assertTierAndCosts(121D, CreditTier.THREE_MINUTE, 400L, 600L);
        assertTierAndCosts(180D, CreditTier.THREE_MINUTE, 400L, 600L);
    }

    private void assertTierAndCosts(
            double durationSec,
            CreditTier expectedTier,
            long expectedAnalysisCost,
            long expectedGenerationCost) {
        CreditTier tier = policy.tierForDurationSec(durationSec);

        assertThat(tier).isEqualTo(expectedTier);
        assertThat(policy.analysisCost(tier)).isEqualTo(expectedAnalysisCost);
        assertThat(policy.generationCost(tier)).isEqualTo(expectedGenerationCost);
    }
}

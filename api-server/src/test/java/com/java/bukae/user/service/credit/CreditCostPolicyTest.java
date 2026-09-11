package com.java.bukae.user.service.credit;

import com.java.bukae.user.config.CreditProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
                600L);
        policy = new CreditCostPolicy(properties);
    }

    @Test
    void tierAndCosts_shouldFollowConfirmedDurationBoundaries() {
        assertTierAndCosts(60D, CreditTier.ONE_MINUTE, 300L, 400L);
        assertTierAndCosts(61D, CreditTier.TWO_MINUTE, 350L, 500L);
        assertTierAndCosts(120D, CreditTier.TWO_MINUTE, 350L, 500L);
        assertTierAndCosts(121D, CreditTier.THREE_MINUTE, 400L, 600L);
        assertTierAndCosts(180D, CreditTier.THREE_MINUTE, 400L, 600L);
        assertThat(policy.referenceAnalysisCost(CreditTier.ONE_MINUTE)).isEqualTo(200L);
        assertThat(policy.referenceAnalysisCost(CreditTier.TWO_MINUTE)).isEqualTo(250L);
        assertThat(policy.referenceAnalysisCost(CreditTier.THREE_MINUTE)).isEqualTo(300L);
        assertThat(policy.maxReferenceAnalysisCost()).isEqualTo(300L);
        assertThat(policy.referencePromptUnlockCost()).isEqualTo(200L);
        assertThat(policy.referenceReportUnlockCost()).isEqualTo(100L);
        assertThat(policy.referenceIdeationCost()).isEqualTo(200L);
    }

    @Test
    void ideationCostBindsDefaultAndConfiguredValuesWithinExistingTransactionLimit() {
        CreditProperties defaults = new Binder(new MapConfigurationPropertySource(
                Map.of("app.credit.reference-ideation-cost", "200")))
                .bind("app.credit", Bindable.of(CreditProperties.class)).get();
        assertThat(defaults.initialGrant()).isEqualTo(1_000L);
        assertThat(defaults.referenceIdeationCost()).isEqualTo(200L);
        for (long cost : new long[]{1L, 350L, 1_000_000L}) {
            assertThat(new CreditCostPolicy(bindIdeationCost(cost)).referenceIdeationCost()).isEqualTo(cost);
        }
        for (long cost : new long[]{0L, -1L, 1_000_001L}) {
            assertThatThrownBy(() -> bindIdeationCost(cost))
                    .hasRootCauseInstanceOf(IllegalArgumentException.class);
        }
    }

    private CreditProperties bindIdeationCost(long cost) {
        return new Binder(new MapConfigurationPropertySource(
                Map.of("app.credit.reference-ideation-cost", Long.toString(cost))))
                .bind("app.credit", Bindable.of(CreditProperties.class)).get();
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

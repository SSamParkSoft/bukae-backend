package com.java.bukae.user.service.credit;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.config.CreditProperties;
import com.java.bukae.user.dto.credit.CreditQuoteResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CreditQuoteServiceTest {

    private CreditQuoteService service;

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
        service = new CreditQuoteService(new CreditCostPolicy(properties));
    }

    @Test
    void quote_shouldReturnServerAuthoritativeGenerationCost() {
        CreditQuoteResponse response = service.quote(CreditOperation.GENERATION, 120.5D);

        assertThat(response.operation()).isEqualTo(CreditOperation.GENERATION);
        assertThat(response.durationSec()).isEqualTo(120.5D);
        assertThat(response.tier()).isEqualTo(CreditTier.THREE_MINUTE);
        assertThat(response.requiredCredits()).isEqualTo(600L);
    }

    @Test
    void analysisQuote_withoutDuration_shouldReturnMaximumReserveCost() {
        CreditQuoteResponse response = service.quote(CreditOperation.ANALYSIS, null);

        assertThat(response.operation()).isEqualTo(CreditOperation.ANALYSIS);
        assertThat(response.durationSec()).isNull();
        assertThat(response.tier()).isEqualTo(CreditTier.THREE_MINUTE);
        assertThat(response.requiredCredits()).isEqualTo(400L);
    }

    @Test
    void generationQuote_withoutDuration_shouldBeRejected() {
        assertThatThrownBy(() -> service.quote(CreditOperation.GENERATION, null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void quote_shouldRejectUnsupportedDurations() {
        assertThatThrownBy(() -> service.quote(CreditOperation.ANALYSIS, 0D))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.quote(CreditOperation.ANALYSIS, 180.001D))
                .isInstanceOf(BusinessException.class);
    }
}

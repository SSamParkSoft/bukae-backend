package com.java.bukae.project.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceDurationCanonicalizerTest {

    @Test
    void acceptsOnlyAlreadyCanonicalScaleThreeDuration() {
        assertThat(ReferenceDurationCanonicalizer.validateCanonical("84.123"))
                .isEqualTo(new BigDecimal("84.123"));
        assertThat(ReferenceDurationCanonicalizer.validateCanonical("180.000"))
                .isEqualTo(new BigDecimal("180.000"));
    }

    @Test
    void rejectsOnlyAfterCanonicalFloorIsNonPositiveOrAboveMaximum() {
        assertThatThrownBy(() -> ReferenceDurationCanonicalizer.validateCanonical("0.000"))
                .isInstanceOf(ReferenceDurationContractException.class);
        assertThatThrownBy(() -> ReferenceDurationCanonicalizer.validateCanonical("84.1239"))
                .isInstanceOf(ReferenceDurationContractException.class);
        assertThatThrownBy(() -> ReferenceDurationCanonicalizer.validateCanonical("180.0009"))
                .isInstanceOf(ReferenceDurationContractException.class);
        assertThatThrownBy(() -> ReferenceDurationCanonicalizer.validateCanonical("180.001"))
                .isInstanceOf(ReferenceDurationContractException.class);
    }
}

package com.java.bukae.project.workflow;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TemporalWorkflowPropertiesTest {

    @Test
    void referenceRecoveryControls_defaultToDisabledWithoutATarget() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();

        assertThat(properties.isReferenceRecoveryEnabled()).isFalse();
        assertThat(properties.getReferenceRecoveryReferenceAnalysisId()).isEmpty();
        assertThat(properties.getReferenceRecoveryCreditEventId()).isEmpty();
        assertThat(properties.getReferenceRecoveryPayloadSha256()).isEmpty();
        assertThat(properties.getReferenceRecoveryMaxAttempts()).isEqualTo(1);
    }
}

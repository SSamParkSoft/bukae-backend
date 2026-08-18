package com.java.bukae.project.service;

import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.ReferenceAnalysisV1Fixture;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceAnalysisCanonicalResultValidatorTest {

    private final ReferenceAnalysisCanonicalResultValidator validator =
            new ReferenceAnalysisCanonicalResultValidator();

    @Test
    void acceptsCanonicalUnderscoreSchemaVersion() {
        assertThatCode(() -> validator.validate(ReferenceAnalysisV1Fixture.result()))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsPublicResponseSchemaVersionAtCanonicalBoundary() {
        Map<String, Object> result = ReferenceAnalysisV1Fixture.result();
        result.put("schemaVersion", "reference-analysis-response.v1");

        assertThatThrownBy(() -> validator.validate(result))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class)
                .extracting(error -> ((com.java.bukae.exception.BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void acceptsExactDurationBoundaryAndRejectsAnyTimestampOverflow() {
        assertThatCode(() -> validator.validate(
                        ReferenceAnalysisV1Fixture.result(), new BigDecimal("1.500")))
                .doesNotThrowAnyException();

        Map<String, Object> overflow = ReferenceAnalysisV1Fixture.result();
        ((Map<String, Object>) ((java.util.List<?>) overflow.get("frameworkStages")).getFirst())
                .put("endSec", new BigDecimal("1.501"));

        assertThatThrownBy(() -> validator.validate(overflow, new BigDecimal("1.500")))
                .isInstanceOf(ReferenceDurationContractException.class)
                .hasMessage(ReferenceDurationContractException.PUBLIC_CODE);
    }
}

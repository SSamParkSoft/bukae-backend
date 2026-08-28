package com.java.bukae.project.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceAnalysisV3CanonicalResultValidatorTest {
    private static final String ROOT =
            "contracts/reference-analysis-common-insights-v3/individual-v3-bundle-r1/fixtures/";
    private final ReferenceAnalysisV3CanonicalResultValidator validator =
            new ReferenceAnalysisV3CanonicalResultValidator();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void acceptsApprovedIndividualV3Fixture() throws Exception {
        assertThatCode(() -> validator.validate(fixture("individual-v3-valid.json"), new BigDecimal("84.5")))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsEveryApprovedNegativeIndividualV3Fixture() {
        List<String> names = List.of(
                "individual-v3-invalid-root-unknown-key.json",
                "individual-v3-invalid-scene-gap.json",
                "individual-v3-invalid-evidence-linkage.json",
                "individual-v3-invalid-stage-missing-evidence.json");

        for (String name : names) {
            assertThatThrownBy(() -> validator.validate(fixture(name), new BigDecimal("84.5")))
                    .as(name)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void durationAwareTestFixtureCoversItsAuthoritativeDuration() {
        assertThatCode(() -> validator.validate(ReferenceAnalysisV3Fixture.result(new BigDecimal("1.5")), new BigDecimal("1.5")))
                .doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(ReferenceAnalysisV3Fixture.result(new BigDecimal("120")), new BigDecimal("120")))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> validator.validate(ReferenceAnalysisV3Fixture.result(), new BigDecimal("120")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Map<String, Object> fixture(String name) throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(ROOT + name)) {
            if (input == null) throw new IllegalStateException("missing canonical fixture " + name);
            return objectMapper.readValue(input, new TypeReference<>() { });
        }
    }
}

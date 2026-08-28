package com.java.bukae.project.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommonReferenceAnalysisContractValidatorTest {
    private static final String ROOT = "contracts/reference-analysis-common-insights-v3/fixtures/";
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final CommonReferenceAnalysisContractValidator validator = new CommonReferenceAnalysisContractValidator();

    @Test
    void senderAcceptsOnlyTheCanonicalV4RequestFixtures() throws Exception {
        validator.validateWorkflowInput(map("request-valid-2.json"));
        validator.validateWorkflowInput(map("request-valid-5.json"));

        assertThatThrownBy(() -> validator.validateWorkflowInput(map("request-invalid-project.json")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validateWorkflowInput(map("request-invalid-nested-common.json")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validateWorkflowInput(map("request-invalid-lossy-v3-leaf.json")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void receiverAcceptsOnlyCanonicalV3ResultsGroundedInSubmittedLeaves() throws Exception {
        Map<String, Object> request = map("request-valid-2.json");
        List<UUID> sourceIds = list(request.get("sourceIds")).stream().map(value -> UUID.fromString(String.valueOf(value))).toList();
        List<Map<String, Object>> leaves = list(request.get("leaves")).stream().map(this::map).toList();

        validator.validateResult(map("result-valid-3.json"), sourceIds, leaves);
        validator.validateResult(map("result-valid-4-external-evidence.json"), sourceIds, leaves);

        assertThatThrownBy(() -> validator.validateResult(map("result-invalid-two-insights.json"), sourceIds, leaves))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validateResult(map("result-invalid-unresolved-evidence-ref.json"), sourceIds, leaves))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validateResult(map("result-invalid-ungrounded-external-evidence.json"), sourceIds, leaves))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Map<String, Object> map(String name) throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(ROOT + name)) {
            if (input == null) throw new IllegalArgumentException("missing fixture " + name);
            return objectMapper.readValue(input, new TypeReference<>() { });
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) { return (Map<String, Object>) value; }
    private List<?> list(Object value) { return (List<?>) value; }
}

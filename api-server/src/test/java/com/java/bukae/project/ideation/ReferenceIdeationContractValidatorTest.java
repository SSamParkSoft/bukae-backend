package com.java.bukae.project.ideation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceIdeationContractValidatorTest {
    private static final String ROOT = "contracts/reference-ideation-internal-v1/fixtures/";
    private final ObjectMapper mapper = new ObjectMapper();
    private final ReferenceIdeationContractValidator validator = new ReferenceIdeationContractValidator();

    @Test
    void acceptsCanonicalInputAndBindsFourIdeasWithOppositeRoles() throws Exception {
        Map<String, Object> input = fixture("request-valid.json");
        validator.validateInput(input);
        Map<String, Object> result = validator.bindResult(fixture("llm-result-valid.json"), ids(input));
        assertThat(result.get("schemaVersion")).isEqualTo("reference-ideation.v1");
        List<?> ideas = (List<?>) result.get("ideas");
        assertThat(ideas).hasSize(4);
        assertThat(((Map<?, ?>) ideas.get(0)).get("topicSourceId")).isEqualTo(ids(input).get(0));
        assertThat(((Map<?, ?>) ideas.get(0)).get("styleSourceId")).isEqualTo(ids(input).get(1));
        assertThat(((Map<?, ?>) ideas.get(1)).get("topicSourceId")).isEqualTo(ids(input).get(1));
        assertThat(((Map<?, ?>) ideas.get(1)).get("styleSourceId")).isEqualTo(ids(input).get(0));
    }

    @Test
    void rejectsInputUnknownKeysAndIncompleteSummary() throws Exception {
        Map<String, Object> input = fixture("request-valid.json");
        input.put("unexpected", true);
        assertThatThrownBy(() -> validator.validateInput(input)).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> incomplete = fixture("request-valid.json");
        ((Map<String, Object>) ((List<?>) incomplete.get("sources")).getFirst()).put("videoSummary", Map.of("content", "x", "flow", "y", "threeLineSummary", List.of("x")));
        assertThatThrownBy(() -> validator.validateInput(incomplete)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsWrongIdeaOrderEmptyNarrativeAndWrongExampleCount() throws Exception {
        Map<String, Object> llm = fixture("llm-result-valid.json");
        List<Map<String, Object>> ideas = new ArrayList<>((List<Map<String, Object>>) llm.get("ideas"));
        Map<String, Object> first = new java.util.LinkedHashMap<>(ideas.getFirst());
        first.put("type", "FORMAT_CREATION");
        ideas.set(0, first);
        llm.put("ideas", ideas);
        assertThatThrownBy(() -> validator.validateLlmResult(llm)).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> valid = fixture("llm-result-valid.json");
        ((Map<String, Object>) ((List<?>) valid.get("ideas")).getFirst()).put("title", " ");
        assertThatThrownBy(() -> validator.validateLlmResult(valid)).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> examples = fixture("llm-result-valid.json");
        ((Map<String, Object>) ((List<?>) examples.get("ideas")).get(3)).put("applicationExamples", List.of("1", "2", "3"));
        assertThatThrownBy(() -> validator.validateLlmResult(examples)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void boundResultRejectsRoleSwap() throws Exception {
        Map<String, Object> input = fixture("request-valid.json");
        Map<String, Object> bound = validator.bindResult(fixture("llm-result-valid.json"), ids(input));
        ((Map<String, Object>) ((List<?>) bound.get("ideas")).getFirst()).put("styleSourceId", ids(input).get(0));
        assertThatThrownBy(() -> validator.validateBoundResult(bound, ids(input))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonCanonicalUuidStrings() throws Exception {
        Map<String, Object> input = fixture("request-valid.json");
        input.put("referenceIdeationId", "1-1-1-1-1");
        assertThatThrownBy(() -> validator.validateInput(input)).isInstanceOf(IllegalArgumentException.class);
    }

    private List<UUID> ids(Map<String, Object> input) { return ((List<?>) input.get("sourceIds")).stream().map(value -> UUID.fromString(String.valueOf(value))).toList(); }
    private Map<String, Object> fixture(String name) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(ROOT + name)) {
            if (in == null) throw new IllegalArgumentException("missing fixture " + name);
            return mapper.readValue(in, new TypeReference<>() { });
        }
    }
}

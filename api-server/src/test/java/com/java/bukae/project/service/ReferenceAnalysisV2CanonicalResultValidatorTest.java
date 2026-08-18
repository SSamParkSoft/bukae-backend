package com.java.bukae.project.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.ReferenceAnalysisV1Fixture;
import com.java.bukae.project.ReferenceAnalysisV2Fixture;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceAnalysisV2CanonicalResultValidatorTest {

    private final ReferenceAnalysisV2CanonicalResultValidator validator =
            new ReferenceAnalysisV2CanonicalResultValidator();

    @Test
    void acceptsClosedV2FixtureAndOverallStyleSixStringObject() {
        assertThatCode(() -> validator.validate(
                ReferenceAnalysisV2Fixture.result(), new BigDecimal("1.500")))
                .doesNotThrowAnyException();
    }

    @Test
    void acceptsCanonicalTaskOwnerCompletedEnvelope() throws Exception {
        Map<String, Object> envelope;
        try (InputStream input = getClass().getResourceAsStream(
                "/reference-analysis-response-v2/completed.json")) {
            envelope = new ObjectMapper().readValue(input, new TypeReference<>() {
            });
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) envelope.get("result");
        assertThatCode(() -> validator.validate(result, new BigDecimal("10.000")))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsV1PayloadAtV2Boundary() {
        assertThatThrownBy(() -> validator.validate(ReferenceAnalysisV1Fixture.result()))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class)
                .extracting(error -> ((com.java.bukae.exception.BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void rejectsUnknownSceneId() {
        Map<String, Object> result = ReferenceAnalysisV2Fixture.result();
        Map<String, Object> stage = stage(result);
        stage.put("sceneIds", List.of("missing-scene"));

        assertThatThrownBy(() -> validator.validate(result, new BigDecimal("1.500")))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
    }

    @Test
    void rejectsDuplicateOwnershipAndOrphanScene() {
        Map<String, Object> result = ReferenceAnalysisV2Fixture.result();
        List<Map<String, Object>> scenes = new ArrayList<>(objectList(result.get("scenes")));
        result.put("scenes", scenes);
        scenes.add(scene("scene-2", 0.0d, 1.5d));
        List<Map<String, Object>> stages = objectList(result.get("frameworkStages"));
        stages.getFirst().put("sceneIds", List.of("scene-1", "scene-1"));

        assertThatThrownBy(() -> validator.validate(result, new BigDecimal("1.500")))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
    }

    @Test
    void rejectsStageBoundsThatDoNotMatchLinkedScene() {
        Map<String, Object> result = ReferenceAnalysisV2Fixture.result();
        stage(result).put("endSec", 1.4d);

        assertThatThrownBy(() -> validator.validate(result, new BigDecimal("1.500")))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
    }

    @Test
    void rejectsDurationOverflowBeforePersistence() {
        assertThatThrownBy(() -> validator.validate(
                        ReferenceAnalysisV2Fixture.result(), new BigDecimal("1.499")))
                .isInstanceOf(ReferenceDurationContractException.class)
                .hasMessage(ReferenceDurationContractException.PUBLIC_CODE);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> stage(Map<String, Object> result) {
        return ((List<Map<String, Object>>) result.get("frameworkStages")).getFirst();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> objectList(Object value) {
        return (List<Map<String, Object>>) value;
    }

    private Map<String, Object> scene(String id, double start, double end) {
        Map<String, Object> scene = new LinkedHashMap<>();
        scene.put("id", id);
        scene.put("startSec", start);
        scene.put("endSec", end);
        scene.put("subject", "subject");
        scene.put("action", "action");
        scene.put("camera", "camera");
        scene.put("framing", "framing");
        scene.put("composition", "composition");
        scene.put("captionSignals", List.of("caption"));
        scene.put("audioSignals", List.of("audio"));
        scene.put("visibleContent", "visible");
        scene.put("narrativeFunction", "function");
        return scene;
    }
}

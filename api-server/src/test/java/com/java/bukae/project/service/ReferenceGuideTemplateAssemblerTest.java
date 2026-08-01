package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceGuideTemplateAssemblerTest {

    private final ReferenceGuideTemplateAssembler assembler = new ReferenceGuideTemplateAssembler(new ObjectMapper());

    @Test
    void assemble_shouldProduceReferenceTemplateV1WithRequiredTransitionAndIds() {
        UUID analysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        Map<String, Object> result = result(sourceId);

        Map<String, Object> envelope = assembler.assemble(analysisId, result);

        assertThat(envelope).containsEntry("contractVersion", "reference_template.v1");
        assertThat(envelope).containsEntry("referenceAnalysisId", analysisId.toString());
        assertThat(envelope).containsEntry("sourceId", sourceId.toString());
        Map<String, Object> framework = (Map<String, Object>) envelope.get("displayFramework");
        List<Map<String, Object>> scenes = (List<Map<String, Object>>) framework.get("scenes");
        assertThat(scenes).hasSize(1);
        assertThat(scenes.getFirst()).containsKey("sceneId");
        assertThat(scenes.getFirst()).containsEntry("sceneNumber", 1);
        Map<String, Object> transition = (Map<String, Object>) scenes.getFirst().get("transition");
        assertThat(transition)
                .containsEntry("type", "unknown")
                .containsEntry("label", "전환 방식 판단 불가")
                .containsEntry("confidence", 0.0d);
        Map<String, Object> generationContext = (Map<String, Object>) envelope.get("generationContext");
        List<String> summary3Lines = (List<String>) generationContext.get("summary3Lines");
        assertThat(summary3Lines)
                .containsExactly("one", "two", "three");
    }

    @Test
    void assemble_shouldRejectMissingSummaryOrTimeline() {
        UUID analysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        Map<String, Object> invalid = result(sourceId);
        invalid.put("summary3Lines", List.of("one", "two"));

        assertThatThrownBy(() -> assembler.assemble(analysisId, invalid))
                .isInstanceOf(BusinessException.class);
    }

    private Map<String, Object> result(UUID sourceId) {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("sourceId", sourceId.toString());
        source.put("originalUrl", "https://www.youtube.com/shorts/demo");
        Map<String, Object> scene = new LinkedHashMap<>();
        scene.put("startTimeSec", 0.0d);
        scene.put("endTimeSec", 2.0d);
        scene.put("visualSummary", "hook");
        return new LinkedHashMap<>(Map.of(
                "schemaVersion", "reference-individual.v1",
                "source", source,
                "summary3Lines", List.of("one", "two", "three"),
                "timeline", List.of(scene),
                "frameworkSteps", Map.of(),
                "style", Map.of(),
                "lenses", List.of()
        ));
    }
}

package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.ReferenceAnalysisV2Fixture;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceGuideTemplateAssemblerTest {

    private final ReferenceGuideTemplateAssembler assembler = new ReferenceGuideTemplateAssembler(new ObjectMapper());

    @Test
    void assemble_shouldMatchExistingAiReferenceTemplateV2GoldenEnvelope() throws Exception {
        UUID analysisId = UUID.randomUUID();
        Map<String, Object> envelope = assembler.assemble(
                analysisId, ReferenceAnalysisV2Fixture.result(), "YOUTUBE", "demo", 1.5d);

        assertThat(envelope.keySet()).containsExactly(
                "contractVersion", "displayFramework", "slots", "sourceMappings",
                "replacementDirectives", "sceneAdaptationDrafts", "adaptedScenes",
                "fixedOverlayNote", "generationContext");
        assertThat(envelope.get("contractVersion")).isEqualTo("reference_template.v1");
        assertThat(envelope.get("slots")).isEqualTo(List.of());
        assertThat(envelope.get("sourceMappings")).isEqualTo(List.of());
        assertThat(envelope.get("replacementDirectives")).isEqualTo(List.of());
        assertThat(envelope.get("sceneAdaptationDrafts")).isEqualTo(List.of());
        assertThat(envelope.get("adaptedScenes")).isEqualTo(List.of());
        assertThat(envelope.get("fixedOverlayNote")).isEqualTo(Map.of(
                "cardRole", "", "editingGuidance", "", "sourceSpecificElements", List.of()));

        Map<String, Object> framework = object(envelope.get("displayFramework"));
        List<Map<String, Object>> scenes = list(framework.get("scenes"));
        assertThat(scenes).hasSize(1);
        assertThat(scenes.getFirst().keySet()).containsExactly(
                "sceneId", "sceneNumber", "timeRange", "role", "subtitle",
                "spokenTranscript", "scriptSource", "visualSummary", "transition", "slotIds");
        assertThat(scenes.getFirst()).containsEntry("sceneId", "scene-1")
                .containsEntry("sceneNumber", 1)
                .containsEntry("timeRange", "0.000s-1.500s")
                .containsEntry("role", "hook")
                .containsEntry("subtitle", "first line")
                .containsEntry("spokenTranscript", "")
                .containsEntry("scriptSource", "subtitle")
                .containsEntry("visualSummary", "Opening visual")
                .containsEntry("slotIds", List.of());
        assertThat(scenes.getFirst().get("transition")).isEqualTo(Map.of(
                "type", "unknown", "label", "전환 방식 판단 불가", "evidence", "", "confidence", 0.0d));

        Map<String, Object> generationContext = object(envelope.get("generationContext"));
        assertThat(generationContext.keySet()).containsExactly(
                "version", "templateIntent", "scriptSourceChoice", "source", "videoSummary",
                "overallStyle", "exportPrompt", "stageCount", "transcriptSegmentCount");
        assertThat(generationContext).containsEntry("version", "reference_template.v1")
                .containsEntry("templateIntent", "preserve_reference_subtitle_and_scene_flow_with_user_replacements")
                .containsEntry("scriptSourceChoice", "subtitle")
                .containsEntry("stageCount", 1)
                .containsEntry("transcriptSegmentCount", 1)
                .doesNotContainKey("analysisRawPayload");
        assertThat(new ObjectMapper().writeValueAsBytes(generationContext).length)
                .isLessThanOrEqualTo(12_000);
    }

    @Test
    void assemble_shouldRejectInvalidCanonicalShapeBeforeRenderer() {
        Map<String, Object> invalid = ReferenceAnalysisV2Fixture.result();
        invalid.remove("videoSummary");

        assertThatThrownBy(() -> assembler.assemble(
                UUID.randomUUID(), invalid, "YOUTUBE", "demo", 1.5d))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("key set");
    }

    @Test
    void assemble_shouldFailClosedWhenGenerationContextExceedsUtf8ByteLimit() {
        Map<String, Object> oversized = ReferenceAnalysisV2Fixture.result();
        Map<String, Object> summary = (Map<String, Object>) oversized.get("videoSummary");
        summary.put("content", "가".repeat(20_000));

        assertThatThrownBy(() -> assembler.assemble(
                UUID.randomUUID(), oversized, "YOUTUBE", "demo", 1.5d))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("12,000 UTF-8 bytes");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> object(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(Object value) {
        return (List<Map<String, Object>>) value;
    }
}

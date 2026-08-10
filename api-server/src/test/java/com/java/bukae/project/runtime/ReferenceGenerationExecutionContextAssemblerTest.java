package com.java.bukae.project.runtime;

import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.ReferenceAnalysis;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceGenerationExecutionContextAssemblerTest {

    @Test
    void assemble_shouldExposeTheSavedEnvelopeAtBothReferenceContextKeys() {
        UUID projectId = UUID.randomUUID();
        UUID generationId = UUID.randomUUID();
        UUID briefId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>(Map.of(
                "contractVersion", "reference_template.v1",
                "displayFramework", Map.of("scenes", List.of(), "slots", List.of()),
                "generationContext", Map.of("referenceAnalysisId", analysisId.toString())
        ));
        BriefVersion brief = BriefVersion.create(
                projectId, null, 1, BriefStatus.APPROVED, "REFERENCE_V1", "title",
                new LinkedHashMap<>(Map.of("referenceTemplate", envelope)), Map.of(), Map.of(), "summary");
        GenerationRequest request = GenerationRequest.createReferenceGuide(projectId, briefId, envelope);
        ReferenceAnalysis analysis = null;

        var response = new ReferenceGenerationExecutionContextAssembler().assemble(
                projectId, generationId, request, brief, analysis);

        assertThat(response.selectedCreationMode()).isEqualTo("reference_template");
        assertThat(response.benchmarkAnalysisId()).isNull();
        assertThat(response.referenceTemplate()).isEqualTo(envelope);
        assertThat(response.referenceTemplatePayload()).isEqualTo(envelope);
        assertThat(response.benchmarkProfile()).isEmpty();
        assertThat(response.productFactSheet()).isEmpty();
    }
}

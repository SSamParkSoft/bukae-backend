package com.java.bukae.project.runtime;

import com.java.bukae.project.dto.internal.response.GenerationExecutionContextResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.SelectedCreationMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GenerationExecutionContextAssemblerTest {

    private final GenerationExecutionContextAssembler assembler = new GenerationExecutionContextAssembler();

    @Test
    @DisplayName("generation execution context는 reference template preparation 결과와 사용자 payload를 포함해야 한다")
    void assemble_shouldIncludeReferenceTemplateContext() {
        UUID projectId = UUID.randomUUID();
        UUID benchmarkAnalysisId = UUID.randomUUID();
        UUID preparationId;
        BriefVersion briefVersion = BriefVersion.create(
                projectId,
                UUID.randomUUID(),
                1,
                BriefStatus.APPROVED,
                "temporal_planning",
                "brief",
                Map.of("title", "brief"),
                Map.of(),
                Map.of(),
                "summary"
        );
        ReferenceTemplatePreparation preparation = ReferenceTemplatePreparation.create(
                projectId,
                benchmarkAnalysisId,
                Map.of()
        );
        preparation.complete(Map.of(
                "displayFramework", Map.of("title", "framework"),
                "slots", List.of(Map.of("slotKey", "product_name")),
                "generationContext", Map.of("templateId", "ref-1")
        ));
        preparationId = preparation.getPreparationId();
        Map<String, Object> userPayload = Map.of("slotInputs", List.of(Map.of("slotKey", "product_name", "value", "신제품")));
        GenerationRequest generationRequest = GenerationRequest.create(
                projectId,
                briefVersion.getBriefVersionId(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1",
                SelectedCreationMode.REFERENCE_TEMPLATE,
                benchmarkAnalysisId,
                preparationId,
                userPayload
        );
        BenchmarkAnalysis benchmarkAnalysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(benchmarkAnalysisId)
                .projectId(projectId)
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of("hook", "problem"))
                .benchmarkDna(Map.of("pace", "fast"))
                .riskReport(Map.of())
                .analysisRawPayload(Map.of("normalized_analysis_tabs", Map.of()))
                .completedAt(LocalDateTime.now())
                .build();
        ProductFactSheet factSheet = ProductFactSheet.create(
                projectId,
                UUID.randomUUID(),
                ContentCategory.PRODUCT_PROMOTION,
                Map.of("coreSubject", "상품")
        );

        GenerationExecutionContextResponse response = assembler.assemble(
                projectId,
                generationRequest.getGenerationRequestId(),
                generationRequest,
                briefVersion,
                benchmarkAnalysis,
                factSheet,
                null,
                preparation
        );

        assertThat(response.selectedCreationMode()).isEqualTo("reference_template");
        assertThat(response.benchmarkAnalysisId()).isEqualTo(benchmarkAnalysisId);
        assertThat(response.referenceTemplatePreparationId()).isEqualTo(preparationId);
        assertThat(response.referenceTemplatePayload()).isEqualTo(userPayload);
        assertThat(response.referenceTemplatePreparation()).containsKey("generationContext");

        GenerationRequest directRequest = GenerationRequest.create(
                projectId,
                briefVersion.getBriefVersionId(),
                "DIRECT_BENCHMARK_V1",
                1,
                "mvp.prompt.v1",
                "template.route.v1",
                SelectedCreationMode.STANDARD,
                benchmarkAnalysisId,
                null,
                Map.of(
                        "directIdempotencyKey", "direct-key",
                        "directRequestHash", "hash"
                )
        );
        GenerationExecutionContextResponse directResponse = assembler.assemble(
                projectId,
                directRequest.getGenerationRequestId(),
                directRequest,
                briefVersion,
                benchmarkAnalysis,
                factSheet,
                null,
                preparation
        );

        assertThat(directResponse.referenceTemplatePayload()).isEmpty();
    }
}

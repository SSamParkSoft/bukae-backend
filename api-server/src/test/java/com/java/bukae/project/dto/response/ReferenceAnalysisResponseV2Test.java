package com.java.bukae.project.dto.response;

import com.java.bukae.project.ReferenceAnalysisV1Fixture;
import com.java.bukae.project.ReferenceAnalysisV2Fixture;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceAnalysisResponseV2Test {

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "SOURCE_AGE_RESTRICTED,연령 제한이 있는 영상은 분석할 수 없습니다. 다른 영상 링크를 입력해 주세요.",
            "SOURCE_ACCESS_RESTRICTED,원본 플랫폼에서 접근이 제한된 영상입니다. 공개된 다른 영상 링크를 입력해 주세요."})
    void restrictionProjectsSafeFailure(String code, String message) {
        var analysis = ReferenceAnalysis.create(UUID.randomUUID(), UUID.randomUUID(), "https://youtu.be/restricted",
                "YOUTUBE", "restricted", null, null, UUID.randomUUID().toString(), Set.of());
        analysis.fail(com.java.bukae.project.entity.ReferenceFailure.valueOf(code));
        assertThat(ReferenceAnalysisResponse.from(analysis).failure())
                .isEqualTo(new ReferenceAnalysisFailureResponse(code, message, false));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(com.java.bukae.project.entity.ReferenceFailure.class)
    void optInFailureContractPreservesCodesWithoutChangingLegacyFields(
            com.java.bukae.project.entity.ReferenceFailure failure) {
        var analysis = ReferenceAnalysis.create(UUID.randomUUID(), UUID.randomUUID(), "https://youtu.be/failed",
                "YOUTUBE", "failed", "제목", "메모", UUID.randomUUID().toString(), Set.of());
        analysis.fail(failure);
        var legacy = ReferenceAnalysisResponse.from(analysis);
        var opted = ReferenceAnalysisResponse.from(analysis, true, false, true, true);
        String expectedCode = failure == com.java.bukae.project.entity.ReferenceFailure.DURATION_CONTRACT_INVALID
                ? "REFERENCE_DURATION_CONTRACT_INVALID" : failure.name();
        assertThat(opted.failure().code()).isEqualTo(expectedCode);
        assertThat(opted.failure().retryable()).isEqualTo(Set.of("KOREAN_NARRATIVE_REQUIRED", "MODEL_OUTPUT_INVALID",
                "PROVIDER_TEMPORARY_ERROR", "PROVIDER_RATE_LIMITED").contains(failure.name()));
        assertThat(legacy.failure().retryable()).isFalse();
        String legacyCode = switch (failure) {
            case PROVIDER_RATE_LIMITED, SOURCE_UNAVAILABLE, SOURCE_AGE_RESTRICTED, SOURCE_ACCESS_RESTRICTED -> failure.name();
            case DURATION_CONTRACT_INVALID -> "REFERENCE_DURATION_CONTRACT_INVALID";
            default -> "INTERNAL";
        };
        assertThat(legacy.failure().code()).isEqualTo(legacyCode);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        var legacyJson = json.valueToTree(legacy);
        var optedJson = json.valueToTree(opted);
        assertThat(legacyJson.has("categoryIds")).isFalse();
        assertThat(optedJson.path("categoryIds").isArray()).isTrue();
        // The extension is detail-only; create/internal response paths retain their original field set.
        assertThat(json.valueToTree(ReferenceAnalysisResponse.from(analysis, true, false, true, false))
                .has("categoryIds")).isFalse();
        assertThat(opted.schemaVersion()).isEqualTo(legacy.schemaVersion());
        var ideation = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(
                UUID.randomUUID(), List.of(), "failed");
        ideation.fail(failure);
        var oldIdeation = com.java.bukae.project.ideation.ReferenceIdeationResponse.from(ideation, List.of());
        var newIdeation = com.java.bukae.project.ideation.ReferenceIdeationResponse.from(ideation, List.of(), false, true);
        assertThat(oldIdeation.failure()).isEqualTo(new ReferenceAnalysisFailureResponse(
                "INTERNAL", "Reference ideation을 처리하지 못했습니다.", false));
        assertThat(newIdeation.failure().code()).isEqualTo(expectedCode);
        assertThat(newIdeation.failure().retryable()).isEqualTo(opted.failure().retryable());
    }

    @Test
    void optInDetailPreservesActualCategoryIds() {
        var category = com.java.bukae.project.entity.ReferenceCategory.create(UUID.randomUUID(), "분류", "분류");
        org.springframework.test.util.ReflectionTestUtils.setField(category, "categoryId", UUID.randomUUID());
        var analysis = ReferenceAnalysis.create(UUID.randomUUID(), UUID.randomUUID(), "https://youtu.be/failed",
                "YOUTUBE", "failed", "제목", "메모", "categories", Set.of(category));
        assertThat(ReferenceAnalysisResponse.from(analysis, true, false, true, true).categoryIds())
                .containsExactly(category.getCategoryId());
    }

    @Test
    void completedLegacyV1ProjectsToFailedV2EnvelopeWithoutResult() {
        ReferenceAnalysis analysis = completed(ReferenceAnalysisV1Fixture.result(), 10.0d);

        ReferenceAnalysisResponse response = ReferenceAnalysisResponse.from(analysis);

        assertThat(response.schemaVersion()).isEqualTo("reference-analysis-response.v3");
        assertThat(response.status()).isEqualTo(ReferenceAnalysisStatus.FAILED);
        assertThat(response.result()).isNull();
        assertThat(response.durationSec()).isEqualByComparingTo("10.0");
        assertThat(response.failure()).isEqualTo(new ReferenceAnalysisFailureResponse(
                "REFERENCE_ANALYSIS_VERSION_UNSUPPORTED",
                "Reference analysis V3 결과를 사용할 수 없습니다.",
                false));
    }

    @Test
    void completedV2KeepsResultAndCompletedStatus() {
        ReferenceAnalysis analysis = completed(ReferenceAnalysisV3Fixture.result(), 1.5d);

        ReferenceAnalysisResponse response = ReferenceAnalysisResponse.from(analysis);

        assertThat(response.status()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
        assertThat(response.failure()).isNull();
        assertThat(response.result()).isNotNull();
    }

    @Test
    void queuedAndMetadataPendingProjectUnknownDurationAsNull() {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                UUID.randomUUID(), UUID.randomUUID(), "https://youtu.be/queued", "YOUTUBE", "queued",
                null, null, "queued-key", Set.of());

        ReferenceAnalysisResponse queued = ReferenceAnalysisResponse.from(analysis);
        analysis.markMetadataPending();
        ReferenceAnalysisResponse metadataPending = ReferenceAnalysisResponse.from(analysis);

        assertThat(queued.status()).isEqualTo(ReferenceAnalysisStatus.QUEUED);
        assertThat(queued.durationSec()).isNull();
        assertThat(metadataPending.status()).isEqualTo(ReferenceAnalysisStatus.METADATA_PENDING);
        assertThat(metadataPending.durationSec()).isNull();
    }

    @Test
    void completedWithoutAuthoritativeDurationIsUnavailable() {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                UUID.randomUUID(), UUID.randomUUID(), "https://youtu.be/no-duration", "YOUTUBE", "no-duration",
                null, null, "no-duration-key", Set.of());
        analysis.markPersisting();
        analysis.complete(ReferenceAnalysisV2Fixture.result());

        ReferenceAnalysisResponse response = ReferenceAnalysisResponse.from(analysis);

        assertThat(response.status()).isEqualTo(ReferenceAnalysisStatus.FAILED);
        assertThat(response.durationSec()).isNull();
        assertThat(response.result()).isNull();
    }

    @Test
    void sourceMetadataWireProjectionOmitsAbsentFieldsAndKeepsListSummarySmall() throws Exception {
        var analysis = completed(ReferenceAnalysisV3Fixture.result(), 1.5d);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        assertThat(json.valueToTree(ReferenceAnalysisResponse.from(analysis)).has("sourceMetadata")).isFalse();
        assertThat(json.valueToTree(ReferenceAnalysisHistoryItemResponse.from(analysis)).has("sourceMetadata")).isFalse();
        analysis.attachSourceMetadata(java.util.Map.of("schemaVersion", "reference-source-metadata.v1",
                "collectedAt", "2026-10-27T01:00:00Z", "viewCount", 0, "caption", "Provider caption"));
        var detail = json.valueToTree(ReferenceAnalysisResponse.from(analysis)).get("sourceMetadata");
        assertThat(detail.get("viewCount").longValue()).isZero();
        assertThat(detail.get("caption").textValue()).isEqualTo("Provider caption");
        assertThat(detail.has("likeCount")).isFalse();
        var summary = json.valueToTree(ReferenceAnalysisHistoryItemResponse.from(analysis)).get("sourceMetadata");
        assertThat(summary.get("viewCount").longValue()).isZero();
        assertThat(summary.has("caption")).isFalse();
        assertThat(summary.has("comments")).isFalse();
    }

    private ReferenceAnalysis completed(java.util.Map<String, Object> result, double durationSec) {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                UUID.randomUUID(), UUID.randomUUID(), "https://youtu.be/reference", "YOUTUBE", "reference",
                "Reference", null, UUID.randomUUID().toString(), Set.of());
        analysis.authorizeMetadata(durationSec, List.of());
        analysis.markPersisting();
        analysis.complete(result);
        return analysis;
    }
}

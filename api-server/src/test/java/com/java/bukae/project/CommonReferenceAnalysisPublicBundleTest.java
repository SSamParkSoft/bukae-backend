package com.java.bukae.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceFailure;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CommonReferenceAnalysisPublicBundleTest {
    private static final String ROOT = "contracts/reference-common-public-v3/";
    private static final List<String> INVENTORY = List.of(
            "schemas/create-request.schema.json", "schemas/response.schema.json", "schemas/history-common-item.schema.json",
            "schemas/error-response.schema.json", "schemas/selected-references-opt-in-response.schema.json", "create-request-valid.json", "create-request-invalid-project.json",
            "create-queued.json", "get-response-analyzing.json", "get-response-persisting.json", "get-response-completed.json",
            "history-common-item-completed.json", "history-common-item-completed-selected-references.json", "history-common-item-completed-selected-references-null.json", "history-common-item-failed.json", "history-failed.json", "get-response-expired.json",
            "error-common-selection-cardinality.json", "error-common-item-not-found.json", "negative-response-unknown-key.json",
            "negative-response-ungrounded-external-evidence.json", "get-response-completed-selected-references.json", "get-response-completed-selected-references-null-video-id.json", "get-response-analyzing-selected-references.json", "negative-opt-in-response-missing-selected-references.json", "negative-opt-in-response-malformed-selected-references.json", "manifest.json", "SHA256SUMS", "BUNDLE_DIGEST");
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void publicBundleIsByteIdenticalBeforeProducerOrConsumerUsesIt() throws Exception {
        byte[] sums = bytes("SHA256SUMS");
        assertThat(hex(sums)).isEqualTo(text("BUNDLE_DIGEST").trim());
        JsonNode manifest = objectMapper.readTree(bytes("manifest.json"));
        List<String> manifestInventory = new ArrayList<>();
        manifest.path("inventory").forEach(value -> manifestInventory.add(value.asText()));
        assertThat(manifestInventory).containsExactlyElementsOf(INVENTORY);
        for (String line : new String(sums, StandardCharsets.UTF_8).split("\\n")) {
            if (line.isBlank()) continue;
            String[] fields = line.split("  ", 2);
            assertThat(fields).hasSize(2);
            assertThat(hex(bytes(fields[1]))).isEqualTo(fields[0]);
        }
    }

    @Test
    void createAndHistoryProducersMatchThePublicV3ConsumerFixtures() throws Exception {
        List<UUID> sourceIds = List.of(
                UUID.fromString("11111111-1111-4111-8111-111111111111"),
                UUID.fromString("22222222-2222-4222-8222-222222222222"));
        CommonReferenceAnalysis queued = CommonReferenceAnalysis.create(UUID.randomUUID(), sourceIds, "공통 분석", "key");
        ReflectionTestUtils.setField(queued, "commonAnalysisId", UUID.fromString("33333333-3333-4333-8333-333333333333"));
        assertFixture("create-queued.json", CommonReferenceAnalysisResponse.from(queued));

        CommonReferenceAnalysis failed = CommonReferenceAnalysis.create(UUID.randomUUID(), sourceIds, null, "key-2");
        ReflectionTestUtils.setField(failed, "commonAnalysisId", UUID.fromString("33333333-3333-4333-8333-333333333334"));
        failed.fail(ReferenceFailure.INTERNAL);
        assertFixture("history-failed.json", CommonReferenceAnalysisResponse.from(failed));

        CommonReferenceAnalysis completed = CommonReferenceAnalysis.create(UUID.randomUUID(), sourceIds, "공통 분석", "key-3");
        ReflectionTestUtils.setField(completed, "commonAnalysisId", UUID.fromString("33333333-3333-4333-8333-333333333338"));
        Map<String, Object> completedPayload = objectMapper.convertValue(read("get-response-completed.json").path("result"), Map.class);
        completed.complete(completedPayload);
        assertFixture("get-response-completed.json", CommonReferenceAnalysisResponse.from(completed));
    }

    @Test
    void completedFixtureKeepsTheStrictV3EvidenceAndExternalEvidenceVariants() throws Exception {
        JsonNode result = read("get-response-completed.json").path("result");
        assertThat(result.path("schemaVersion").asText()).isEqualTo("reference-common.v3");
        assertThat(result.path("insights")).hasSize(3);
        JsonNode absent = result.path("insights").get(0);
        JsonNode nullable = result.path("insights").get(1);
        JsonNode grounded = result.path("insights").get(2);
        assertThat(absent.has("externalEvidence")).isFalse();
        assertThat(nullable.path("externalEvidence").isNull()).isTrue();
        assertThat(grounded.path("externalEvidence").isArray()).isTrue();
        for (JsonNode insight : result.path("insights")) {
            assertThat(insight.fieldNames()).toIterable().contains("title", "concept", "abstraction", "creativeRecombination", "transfer", "evidence");
            JsonNode evidenceRef = insight.path("evidence").get(0).path("evidenceRef");
            assertThat(evidenceRef.fieldNames()).toIterable().containsExactly(
                    "referenceAnalysisId", "frameworkStageId", "startSec", "endSec", "observationSha256");
            assertThat(evidenceRef.path("observationSha256").asText()).matches("[0-9a-f]{64}");
        }
        assertThat(read("negative-response-unknown-key.json").has("unexpected")).isTrue();
        assertThat(read("negative-response-ungrounded-external-evidence.json").path("result").path("insights")).isEmpty();
    }

    private void assertFixture(String name, CommonReferenceAnalysisResponse response) throws Exception {
        JsonNode expected = read(name);
        JsonNode actual = objectMapper.valueToTree(response);
        assertThat(actual).isEqualTo(expected);
    }

    private byte[] bytes(String name) throws IOException {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(ROOT + name)) {
            if (input == null) throw new IOException("missing fixture " + name);
            return input.readAllBytes();
        }
    }

    private JsonNode read(String name) throws IOException {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(ROOT + name)) {
            if (input == null) throw new IOException("missing fixture " + name);
            return objectMapper.readTree(input);
        }
    }

    private String text(String name) throws IOException { return new String(bytes(name), StandardCharsets.UTF_8); }
    private String hex(byte[] value) throws Exception { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
}

package com.java.bukae.project.ideation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisWorkflowImpl;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceIdeationBundleTest {
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Test
    void internalBundleDigestAndMembersArePinned() throws Exception { assertBundle("contracts/reference-ideation-internal-v1/"); }
    @Test
    void publicBundleDigestAndMembersArePinned() throws Exception { assertBundle("contracts/reference-ideation-public-v1/"); }

    @Test
    void artifactUnlockFixturesMatchTheExecutableRequestAndResponseContracts() throws Exception {
        String root = "contracts/reference-ideation-public-v1/";
        for (String artifact : List.of("prompt", "report")) {
            assertSchemaAccepts(root + "schemas/artifact-unlock-request.schema.json",
                    root + "fixtures/artifact-unlock-" + artifact + "-request.json");
        }
        for (String fixture : List.of("prompt", "report", "replay")) {
            String path = root + "fixtures/artifact-unlock-" + fixture + "-response.json";
            assertSchemaAccepts(root + "schemas/artifact-unlock-response.schema.json", path);
            ReferenceIdeationArtifactUnlockResponse response = objectMapper.readValue(
                    bytes(path), ReferenceIdeationArtifactUnlockResponse.class);
            JsonNode serialized = objectMapper.readTree(objectMapper.writeValueAsBytes(response));
            assertThat(serialized).isEqualTo(jsonNode(path));
        }
        JsonNode missingFlags = jsonNode(root + "fixtures/response-completed.json").deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) missingFlags).remove("promptUnlocked");
        assertThat(schema(root + "schemas/response.schema.json").validate(missingFlags)).isNotEmpty();
        JsonNode wrongType = objectMapper.readTree("{\"artifactType\":\"PDF\"}");
        assertThat(schema(root + "schemas/artifact-unlock-request.schema.json").validate(wrongType)).isNotEmpty();
    }

    @Test
    void everyFixtureIsValidatedByItsExecutableSchemaAndRuntimeBoundary() throws Exception {
        ReferenceIdeationContractValidator validator = new ReferenceIdeationContractValidator();

        assertSchemaAccepts("contracts/reference-ideation-internal-v1/schemas/input.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/request-valid.json");
        assertSchemaRejects("contracts/reference-ideation-internal-v1/schemas/input.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/request-invalid-version.json");
        assertSchemaAccepts("contracts/reference-ideation-internal-v1/schemas/input.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/request-invalid-source-order.json");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateInput(json("contracts/reference-ideation-internal-v1/fixtures/request-invalid-source-order.json")))
                .isInstanceOf(IllegalArgumentException.class);

        assertSchemaAccepts("contracts/reference-ideation-internal-v1/schemas/llm-result.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/llm-result-valid.json");
        for (String fixture : List.of("llm-result-invalid-extra.json", "llm-result-invalid-missing.json")) {
            assertSchemaRejects("contracts/reference-ideation-internal-v1/schemas/llm-result.schema.json",
                    "contracts/reference-ideation-internal-v1/fixtures/" + fixture);
        }
        assertSchemaAccepts("contracts/reference-ideation-internal-v1/schemas/llm-result.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/llm-result-invalid-order.json");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateLlmResult(json("contracts/reference-ideation-internal-v1/fixtures/llm-result-invalid-order.json")))
                .isInstanceOf(IllegalArgumentException.class);

        assertSchemaAccepts("contracts/reference-ideation-internal-v1/schemas/result.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/result-bound-valid.json");
        assertSchemaAccepts("contracts/reference-ideation-internal-v1/schemas/result.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/result-bound-invalid-role.json");
        List<UUID> sourceIds = List.of(UUID.fromString("11111111-1111-4111-8111-111111111111"),
                UUID.fromString("22222222-2222-4222-8222-222222222222"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateBoundResult(
                        json("contracts/reference-ideation-internal-v1/fixtures/result-bound-invalid-role.json"), sourceIds))
                .isInstanceOf(IllegalArgumentException.class);

        assertSchemaAccepts("contracts/reference-ideation-internal-v1/schemas/activity-result.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/activity-result-valid.json");
        assertSchemaAccepts("contracts/reference-ideation-internal-v1/schemas/activity-result.schema.json",
                "contracts/reference-ideation-internal-v1/fixtures/activity-result-invalid-envelope.json");
        assertEnvelopeIdentityRejects(json("contracts/reference-ideation-internal-v1/fixtures/activity-result-invalid-envelope.json"));

        assertSchemaAccepts("contracts/reference-ideation-public-v1/schemas/create-request.schema.json",
                "contracts/reference-ideation-public-v1/fixtures/create-request-valid.json");
        for (String fixture : List.of("response-queued.json", "response-completed.json", "response-failed.json")) {
            assertSchemaAccepts("contracts/reference-ideation-public-v1/schemas/response.schema.json",
                    "contracts/reference-ideation-public-v1/fixtures/" + fixture);
            assertSerializedResponseMatchesSchema(fixture);
        }
        assertSchemaAccepts("contracts/reference-ideation-public-v1/schemas/history-response.schema.json",
                "contracts/reference-ideation-public-v1/fixtures/history-response.json");
        assertSerializedHistoryMatchesSchema();
        for (String fixture : List.of("error-invalid-selection.json", "error-not-found.json")) {
            assertSchemaAccepts("contracts/reference-ideation-public-v1/schemas/error-response.schema.json",
                    "contracts/reference-ideation-public-v1/fixtures/" + fixture);
        }
        for (String fixture : List.of("response-invalid-version.json", "response-invalid-missing.json", "response-invalid-extra.json")) {
            assertSchemaRejects("contracts/reference-ideation-public-v1/schemas/response.schema.json",
                    "contracts/reference-ideation-public-v1/fixtures/" + fixture);
        }
        assertSchemaAccepts("contracts/reference-ideation-public-v1/schemas/response.schema.json",
                "contracts/reference-ideation-public-v1/fixtures/response-invalid-source-order.json");
        assertPublicResponseRelationsReject(json("contracts/reference-ideation-public-v1/fixtures/response-invalid-source-order.json"));
    }

    @Test
    void internalRejectionFixturesExerciseTheRuntimeBoundaries() throws Exception {
        ReferenceIdeationContractValidator validator = new ReferenceIdeationContractValidator();
        Map<String, Object> request = json("contracts/reference-ideation-internal-v1/fixtures/request-invalid-version.json");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateInput(request)).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> order = json("contracts/reference-ideation-internal-v1/fixtures/request-invalid-source-order.json");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateInput(order)).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> llmExtra = json("contracts/reference-ideation-internal-v1/fixtures/llm-result-invalid-extra.json");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateLlmResult(llmExtra)).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> llmMissing = json("contracts/reference-ideation-internal-v1/fixtures/llm-result-invalid-missing.json");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateLlmResult(llmMissing)).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> llmOrder = json("contracts/reference-ideation-internal-v1/fixtures/llm-result-invalid-order.json");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateLlmResult(llmOrder)).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> boundRole = json("contracts/reference-ideation-internal-v1/fixtures/result-bound-invalid-role.json");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.validateBoundResult(boundRole,
                List.of(java.util.UUID.fromString("11111111-1111-4111-8111-111111111111"), java.util.UUID.fromString("22222222-2222-4222-8222-222222222222"))))
                .isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> envelope = json("contracts/reference-ideation-internal-v1/fixtures/activity-result-invalid-envelope.json");
        assertEnvelopeIdentityRejects(envelope);
    }

    @Test
    void activityAndBoundSchemasRequireTransferRoleMetadata() throws Exception {
        Map<String, Object> activity = json("contracts/reference-ideation-internal-v1/schemas/activity-result.schema.json");
        Map<String, Object> defs = cast(activity.get("$defs"));
        Map<String, Object> transfer = cast(defs.get("transfer"));
        assertThat((List<String>) transfer.get("required")).contains("topicSourceId", "styleSourceId");
        Map<String, Object> result = json("contracts/reference-ideation-internal-v1/schemas/result.schema.json");
        assertThat((List<String>) result.get("required")).containsExactly("schemaVersion", "ideas");
    }

    private void assertBundle(String root) throws Exception {
        byte[] sums = bytes(root + "SHA256SUMS");
        assertThat(hex(sums)).isEqualTo(text(root + "BUNDLE_DIGEST").trim());
        Map<String, Object> manifest = json(root + "manifest.json");
        Set<String> inventory = new HashSet<>((List<String>) manifest.get("inventory"));
        Set<String> checksummed = new HashSet<>();
        for (String line : new String(sums, StandardCharsets.UTF_8).split("\\n")) {
            if (line.isBlank()) continue;
            String[] fields = line.split("  ", 2);
            assertThat(fields).hasSize(2);
            checksummed.add(fields[1]);
            assertThat(hex(bytes(root + fields[1]))).isEqualTo(fields[0]);
        }
        assertThat(inventory).contains("manifest.json", "SHA256SUMS", "BUNDLE_DIGEST");
        assertThat(checksummed).isEqualTo(inventory.stream()
                .filter(path -> !path.equals("SHA256SUMS") && !path.equals("BUNDLE_DIGEST")).collect(java.util.stream.Collectors.toSet()));
        Path bundle = Paths.get(Objects.requireNonNull(getClass().getClassLoader().getResource(root)).toURI());
        Set<String> actual = new HashSet<>();
        try (var paths = Files.walk(bundle)) {
            paths.filter(Files::isRegularFile).forEach(path -> actual.add(bundle.relativize(path).toString()));
        }
        assertThat(actual).isEqualTo(inventory);
    }
    private byte[] bytes(String path) throws Exception { try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) { if (in == null) throw new IllegalArgumentException("missing " + path); return in.readAllBytes(); } }
    private String text(String path) throws Exception { return new String(bytes(path), StandardCharsets.UTF_8); }
    private String hex(byte[] value) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
    private JsonNode jsonNode(String path) throws Exception { return objectMapper.readTree(bytes(path)); }
    private Schema schema(String path) throws Exception {
        JsonNode node = jsonNode(path);
        String root = path.substring(0, path.lastIndexOf('/'));
        Map<String, String> resources = new LinkedHashMap<>();
        if (root.endsWith("reference-ideation-public-v1/schemas")) {
            resources.put("urn:bukae:reference-ideation-public-v1:response",
                    text("contracts/reference-ideation-public-v1/schemas/response.schema.json"));
        }
        SchemaRegistry registry = SchemaRegistry.builder()
                .defaultDialectId(SpecificationVersion.DRAFT_2020_12.getDialectId())
                .schemas(resources).build();
        String id = node.path("$id").asText();
        return registry.getSchema(SchemaLocation.of("urn:bukae:" + id), node);
    }
    private void assertSchemaAccepts(String schemaPath, String fixturePath) throws Exception {
        List<?> errors = schema(schemaPath).validate(jsonNode(fixturePath));
        assertThat(errors).as("schema errors for %s", fixturePath).isEmpty();
    }
    private void assertSchemaRejects(String schemaPath, String fixturePath) throws Exception {
        List<?> errors = schema(schemaPath).validate(jsonNode(fixturePath));
        assertThat(errors).as("fixture unexpectedly passed schema: %s", fixturePath).isNotEmpty();
    }
    private void assertSerializedResponseMatchesSchema(String fixture) throws Exception {
        ReferenceIdeationResponse dto = objectMapper.readValue(
                bytes("contracts/reference-ideation-public-v1/fixtures/" + fixture), ReferenceIdeationResponse.class);
        assertThat(schema("contracts/reference-ideation-public-v1/schemas/response.schema.json")
                .validate(objectMapper.valueToTree(dto))).isEmpty();
    }
    private void assertSerializedHistoryMatchesSchema() throws Exception {
        ReferenceIdeationHistoryResponse dto = objectMapper.readValue(
                bytes("contracts/reference-ideation-public-v1/fixtures/history-response.json"), ReferenceIdeationHistoryResponse.class);
        assertThat(schema("contracts/reference-ideation-public-v1/schemas/history-response.schema.json")
                .validate(objectMapper.valueToTree(dto))).isEmpty();
    }
    private void assertEnvelopeIdentityRejects(Map<String, Object> envelope) throws Exception {
        Map<String, Object> request = json("contracts/reference-ideation-internal-v1/fixtures/request-valid.json");
        Map<String, Object> valid = json("contracts/reference-ideation-internal-v1/fixtures/activity-result-valid.json");
        // Skip Temporal-only construction; reflection executes the real, stateless private validator.
        CommonReferenceAnalysisWorkflowImpl workflow = org.mockito.Mockito.mock(CommonReferenceAnalysisWorkflowImpl.class);
        var unwrap = CommonReferenceAnalysisWorkflowImpl.class.getDeclaredMethod(
                "unwrapIdeationEnvelope", Map.class, Map.class);
        unwrap.setAccessible(true);
        assertThat(unwrap.invoke(workflow, valid, request)).isEqualTo(valid.get("result"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> unwrap.invoke(workflow, envelope, request))
                .isInstanceOf(java.lang.reflect.InvocationTargetException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("invalid reference ideation activity envelope");
    }
    @SuppressWarnings("unchecked")
    private void assertPublicResponseRelationsReject(Map<String, Object> response) {
        List<String> sourceIds = (List<String>) response.get("sourceIds");
        List<Map<String, Object>> sources = (List<Map<String, Object>>) response.get("sources");
        assertThat(sourceIds).isNotEqualTo(sources.stream().map(source -> source.get("sourceId")).toList());
    }
    @SuppressWarnings("unchecked") private Map<String, Object> json(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IllegalArgumentException("missing " + path);
            return objectMapper.readValue(in, Map.class);
        }
    }
    @SuppressWarnings("unchecked") private Map<String, Object> cast(Object value) { return (Map<String, Object>) value; }
}

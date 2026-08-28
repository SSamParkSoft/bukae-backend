package com.java.bukae.project.service;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Closed validator for the AI-facing Common V4 request and V3 result.
 *
 * <p>The validator deliberately works on the decoded JSON tree represented by
 * maps and lists.  No DTO projection is used for a V3 leaf: its value is
 * checked for the closed root and then retained unchanged by the service.</p>
 */
@Component
public class CommonReferenceAnalysisContractValidator {
    public static final String REQUEST_VERSION = "reference-common-analysis.v4";
    public static final String FIXTURE_VERSION = "reference-analysis-common-insights-fixtures.v2";
    public static final String RESULT_VERSION = "reference-common.v3";

    private static final Set<String> REQUEST_KEYS = Set.of(
            "schemaVersion", "contractVersion", "commonAnalysisId", "sourceIds", "leaves", "workflowId", "runId");
    private static final Set<String> LEAF_KEYS = Set.of("referenceAnalysisId", "sourceId", "source", "result");
    private static final Set<String> SOURCE_KEYS = Set.of("originalUrl", "platform", "durationSec", "platformVideoId");
    private static final Set<String> V3_ROOT_KEYS = Set.of(
            "schemaVersion", "videoSummary", "transcriptSegments", "scenes", "frameworkStages");
    private static final Set<String> RESULT_KEYS = Set.of("schemaVersion", "sourceIds", "insights", "failure");
    private static final Set<String> RESULT_KEYS_WITHOUT_FAILURE = Set.of("schemaVersion", "sourceIds", "insights");
    private static final Set<String> INSIGHT_KEYS = Set.of(
            "title", "concept", "abstraction", "creativeRecombination", "transfer", "evidence");
    private static final Set<String> INSIGHT_KEYS_WITH_EXTERNAL = Set.of(
            "title", "concept", "abstraction", "creativeRecombination", "transfer", "evidence", "externalEvidence");
    private static final Set<String> RECOMBINATION_KEYS = Set.of("intent", "elements", "expectedEffect");
    private static final Set<String> COMPONENT_KEYS = Set.of("evidenceRef", "observation", "structuralRole");
    private static final Set<String> EVIDENCE_KEYS = Set.of("evidenceRef", "observation");
    private static final Set<String> EVIDENCE_REF_KEYS = Set.of(
            "referenceAnalysisId", "frameworkStageId", "startSec", "endSec", "observationSha256");
    private static final Set<String> EXTERNAL_KEYS = Set.of("claim", "sourceTitle", "publisher", "url", "grounding");
    private static final Set<String> GROUNDING_KEYS = Set.of("evidenceRefs", "supportingExcerpt");

    public void validateWorkflowInput(Map<String, Object> request) {
        Map<String, Object> root = map(request);
        exactKeys(root, REQUEST_KEYS);
        uuid(root.get("commonAnalysisId"));
        text(root.get("workflowId"));
        text(root.get("runId"));
        if (!REQUEST_VERSION.equals(root.get("schemaVersion"))
                || !FIXTURE_VERSION.equals(root.get("contractVersion"))) fail();

        List<?> sourceIds = list(root.get("sourceIds"));
        if (sourceIds.size() < 2 || sourceIds.size() > 5) fail();
        List<UUID> orderedSourceIds = uuids(sourceIds);
        if (new HashSet<>(orderedSourceIds).size() != orderedSourceIds.size()) fail();

        List<?> leaves = list(root.get("leaves"));
        if (leaves.size() != orderedSourceIds.size()) fail();
        for (int index = 0; index < leaves.size(); index++) {
            Map<String, Object> leaf = map(leaves.get(index));
            exactKeys(leaf, LEAF_KEYS);
            UUID referenceAnalysisId = uuid(leaf.get("referenceAnalysisId"));
            UUID sourceId = uuid(leaf.get("sourceId"));
            if (!orderedSourceIds.get(index).equals(sourceId)) fail();
            Map<String, Object> source = map(leaf.get("source"));
            exactKeys(source, SOURCE_KEYS);
            text(source.get("originalUrl"));
            text(source.get("platform"));
            text(source.get("platformVideoId"));
            number(source.get("durationSec"));
            validateV3Leaf(map(leaf.get("result")), referenceAnalysisId);
        }
    }

    public void validateResult(Map<String, Object> result, List<UUID> expectedSourceIds,
                               List<Map<String, Object>> submittedLeaves) {
        Map<String, Object> root = map(result);
        if (!RESULT_KEYS.equals(root.keySet()) && !RESULT_KEYS_WITHOUT_FAILURE.equals(root.keySet())) fail();
        if (!RESULT_VERSION.equals(root.get("schemaVersion")) || (root.containsKey("failure") && root.get("failure") != null)) fail();
        List<UUID> actualSourceIds = uuids(list(root.get("sourceIds")));
        if (!expectedSourceIds.equals(actualSourceIds)) fail();

        EvidenceIndex evidence = evidenceIndex(submittedLeaves);
        List<?> insights = list(root.get("insights"));
        if (insights.size() < 3 || insights.size() > 4) fail();
        for (Object rawInsight : insights) validateInsight(map(rawInsight), evidence);
    }

    private void validateInsight(Map<String, Object> insight, EvidenceIndex evidence) {
        Set<String> keys = insight.keySet();
        if (!INSIGHT_KEYS.equals(keys) && !INSIGHT_KEYS_WITH_EXTERNAL.equals(keys)) fail();
        text(insight.get("title"));
        text(insight.get("concept"));
        text(insight.get("abstraction"));
        text(insight.get("transfer"));

        Map<String, Object> recombination = map(insight.get("creativeRecombination"));
        exactKeys(recombination, RECOMBINATION_KEYS);
        text(recombination.get("intent"));
        text(recombination.get("expectedEffect"));
        List<?> components = list(recombination.get("elements"));
        if (components.isEmpty()) fail();
        for (Object rawComponent : components) {
            Map<String, Object> component = map(rawComponent);
            exactKeys(component, COMPONENT_KEYS);
            validateEvidence(map(component.get("evidenceRef")), component.get("observation"), evidence);
            text(component.get("structuralRole"));
        }

        List<?> contentEvidence = list(insight.get("evidence"));
        if (contentEvidence.isEmpty()) fail();
        for (Object rawEvidence : contentEvidence) {
            Map<String, Object> value = map(rawEvidence);
            exactKeys(value, EVIDENCE_KEYS);
            validateEvidence(map(value.get("evidenceRef")), value.get("observation"), evidence);
        }

        if (keys.contains("externalEvidence")) {
            Object rawExternal = insight.get("externalEvidence");
            if (rawExternal == null) return;
            List<?> external = list(rawExternal);
            if (external.isEmpty()) fail();
            for (Object rawExternalValue : external) {
                Map<String, Object> externalValue = map(rawExternalValue);
                exactKeys(externalValue, EXTERNAL_KEYS);
                text(externalValue.get("claim"));
                text(externalValue.get("sourceTitle"));
                text(externalValue.get("publisher"));
                text(externalValue.get("url"));
                Map<String, Object> grounding = map(externalValue.get("grounding"));
                exactKeys(grounding, GROUNDING_KEYS);
                text(grounding.get("supportingExcerpt"));
                List<?> refs = list(grounding.get("evidenceRefs"));
                if (refs.isEmpty()) fail();
                for (Object rawRef : refs) validateEvidence(map(rawRef), null, evidence);
            }
        }
    }

    private void validateEvidence(Map<String, Object> rawRef, Object observation, EvidenceIndex evidence) {
        exactKeys(rawRef, EVIDENCE_REF_KEYS);
        EvidenceRef ref = evidenceRef(rawRef);
        Evidence submitted = evidence.byRef.get(ref);
        if (submitted == null) fail();
        if (observation != null && !submitted.observation.equals(observation)) fail();
    }

    private EvidenceIndex evidenceIndex(List<Map<String, Object>> submittedLeaves) {
        EvidenceIndex index = new EvidenceIndex();
        for (Map<String, Object> leaf : submittedLeaves) {
            exactKeys(leaf, LEAF_KEYS);
            UUID referenceAnalysisId = uuid(leaf.get("referenceAnalysisId"));
            UUID sourceId = uuid(leaf.get("sourceId"));
            Map<String, Object> source = map(leaf.get("source"));
            exactKeys(source, SOURCE_KEYS);
            Map<String, Object> result = map(leaf.get("result"));
            validateV3Leaf(result, referenceAnalysisId);
            if (!index.sourceIds.add(sourceId)) fail();
            List<?> stages = list(result.get("frameworkStages"));
            for (Object rawStage : stages) {
                Map<String, Object> stage = map(rawStage);
                String stageId = text(stage.get("id"));
                for (Object rawEvidence : list(stage.get("videoEvidence"))) {
                    Map<String, Object> value = map(rawEvidence);
                    exactKeys(value, Set.of("referenceAnalysisId", "frameworkStageId", "startSec", "endSec", "observation"));
                    if (!referenceAnalysisId.equals(uuid(value.get("referenceAnalysisId")))
                            || !stageId.equals(text(value.get("frameworkStageId")))) fail();
                    Evidence evidence = new Evidence(new EvidenceRef(
                            referenceAnalysisId, stageId, number(value.get("startSec")),
                            number(value.get("endSec")), sha256(text(value.get("observation")))),
                            text(value.get("observation")));
                    if (evidence.end().compareTo(evidence.start()) < 0 || index.byRef.put(evidence.ref, evidence) != null) fail();
                }
            }
        }
        return index;
    }

    private void validateV3Leaf(Map<String, Object> result, UUID referenceAnalysisId) {
        exactKeys(result, V3_ROOT_KEYS);
        if (!ReferenceAnalysisV3CanonicalResultValidator.SCHEMA_VERSION.equals(result.get("schemaVersion"))) fail();
        map(result.get("videoSummary"));
        list(result.get("transcriptSegments"));
        list(result.get("scenes"));
        List<?> stages = list(result.get("frameworkStages"));
        if (stages.isEmpty()) fail();
        Set<String> stageIds = new HashSet<>();
        for (Object rawStage : stages) {
            Map<String, Object> stage = map(rawStage);
            if (!stageIds.add(text(stage.get("id")))) fail();
            List<?> evidence = list(stage.get("videoEvidence"));
            if (evidence.isEmpty()) fail();
            for (Object rawEvidence : evidence) {
                Map<String, Object> value = map(rawEvidence);
                if (!referenceAnalysisId.equals(uuid(value.get("referenceAnalysisId")))) fail();
                number(value.get("startSec"));
                number(value.get("endSec"));
                text(value.get("observation"));
            }
        }
    }

    private EvidenceRef evidenceRef(Map<String, Object> value) {
        return new EvidenceRef(uuid(value.get("referenceAnalysisId")), text(value.get("frameworkStageId")),
                number(value.get("startSec")), number(value.get("endSec")), text(value.get("observationSha256")));
    }

    private List<UUID> uuids(List<?> values) {
        List<UUID> result = new ArrayList<>();
        for (Object value : values) result.add(uuid(value));
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?>)) fail();
        Map<?, ?> raw = (Map<?, ?>) value;
        if (raw.keySet().stream().anyMatch(key -> !(key instanceof String))) fail();
        return (Map<String, Object>) raw;
    }

    private List<?> list(Object value) {
        if (value instanceof List<?> list) return list;
        fail();
        return List.of();
    }

    private UUID uuid(Object value) {
        try {
            return UUID.fromString(String.valueOf(value));
        } catch (RuntimeException error) {
            fail();
            return null;
        }
    }

    private BigDecimal number(Object value) {
        try {
            return ReferenceDurationCanonicalizer.decimal(value);
        } catch (RuntimeException error) {
            fail();
            return BigDecimal.ZERO;
        }
    }

    private String text(Object value) {
        if (value instanceof String string && StringUtils.hasText(string)) return string;
        fail();
        return "";
    }

    private void exactKeys(Map<String, Object> value, Set<String> expected) {
        if (!expected.equals(value.keySet())) fail();
    }

    private String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private void fail() { throw new IllegalArgumentException("common reference analysis contract is invalid"); }

    private static final class EvidenceIndex {
        private final Set<UUID> sourceIds = new HashSet<>();
        private final Map<EvidenceRef, Evidence> byRef = new java.util.HashMap<>();
    }

    private record EvidenceRef(UUID referenceAnalysisId, String frameworkStageId,
                               BigDecimal start, BigDecimal end, String observationSha256) { }
    private record Evidence(EvidenceRef ref, String observation) {
        private BigDecimal start() { return ref.start; }
        private BigDecimal end() { return ref.end; }
    }
}

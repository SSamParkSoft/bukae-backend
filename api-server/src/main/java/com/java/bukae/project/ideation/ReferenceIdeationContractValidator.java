package com.java.bukae.project.ideation;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class ReferenceIdeationContractValidator {
    public static final String CONTRACT_VERSION = "reference-ideation.v1";
    public static final String INPUT_VERSION = "reference-ideation-input.v1";
    public static final String ACTIVITY_RESULT_VERSION = "reference-ideation-activity-result.v1";
    public static final String RESULT_VERSION = "reference-ideation.v1";
    private static final Set<String> INPUT_KEYS = Set.of("schemaVersion", "contractVersion", "referenceIdeationId", "sourceIds", "sources", "workflowId", "runId");
    private static final Set<String> SOURCE_KEYS = Set.of("sourceId", "referenceAnalysisId", "videoSummary");
    private static final Set<String> SUMMARY_KEYS = Set.of("content", "flow", "threeLineSummary");
    private static final Set<String> RESULT_KEYS = Set.of("schemaVersion", "ideas");
    private static final Set<String> LLM_RESULT_KEYS = Set.of("ideas");
    private static final Set<String> TRANSFER_KEYS = Set.of("type", "title", "direction", "explanation", "productionExample", "hookExample", "derivationSummary");
    private static final Set<String> BOUND_TRANSFER_KEYS = Set.of("type", "topicSourceId", "styleSourceId", "title", "direction", "explanation", "productionExample", "hookExample", "derivationSummary");
    private static final Set<String> FRAMEWORK_KEYS = Set.of("type", "title", "direction", "frameworkExplanation", "sourceApplications", "expansionExplanation", "expansionExample", "contentExample", "derivationSummary");
    private static final Set<String> FORMAT_KEYS = Set.of("type", "title", "direction", "sourcePrincipleExplanation", "newFormatExplanation", "applicationExamples", "sharedDevelopmentExplanation", "hookExample", "derivationSummary");

    public void validateInput(Map<String, Object> input) {
        exact(input, INPUT_KEYS);
        if (!INPUT_VERSION.equals(input.get("schemaVersion")) || !CONTRACT_VERSION.equals(input.get("contractVersion"))) fail();
        uuid(input.get("referenceIdeationId"));
        List<UUID> ids = uuids(input.get("sourceIds"), 2);
        List<?> sources = list(input.get("sources"));
        if (sources.size() != 2) fail();
        for (int i = 0; i < sources.size(); i++) {
            Map<String, Object> source = map(sources.get(i));
            exact(source, SOURCE_KEYS);
            if (!ids.get(i).equals(uuid(source.get("sourceId")))) fail();
            uuid(source.get("referenceAnalysisId"));
            Map<String, Object> summary = map(source.get("videoSummary"));
            exact(summary, SUMMARY_KEYS);
            text(summary.get("content"));
            text(summary.get("flow"));
            if (list(summary.get("threeLineSummary")).size() != 3) fail();
            list(summary.get("threeLineSummary")).forEach(this::text);
        }
        text(input.get("workflowId"));
        text(input.get("runId"));
    }

    public void validateLlmResult(Map<String, Object> result) {
        exact(result, LLM_RESULT_KEYS);
        validateIdeas(list(result.get("ideas")), false, null);
    }

    public Map<String, Object> bindResult(Map<String, Object> llmResult, List<UUID> sourceIds) {
        validateLlmResult(llmResult);
        if (sourceIds == null || sourceIds.size() != 2 || new HashSet<>(sourceIds).size() != 2) fail();
        List<?> rawIdeas = list(llmResult.get("ideas"));
        List<Map<String, Object>> ideas = new ArrayList<>();
        for (int i = 0; i < rawIdeas.size(); i++) {
            Map<String, Object> idea = new LinkedHashMap<>(map(rawIdeas.get(i)));
            if (i < 2) {
                idea.put("topicSourceId", sourceIds.get(i));
                idea.put("styleSourceId", sourceIds.get(1 - i));
            }
            ideas.add(idea);
        }
        Map<String, Object> bound = new LinkedHashMap<>();
        bound.put("schemaVersion", RESULT_VERSION);
        bound.put("ideas", ideas);
        validateBoundResult(bound, sourceIds);
        return bound;
    }

    public void validateBoundResult(Map<String, Object> result, List<UUID> sourceIds) {
        exact(result, RESULT_KEYS);
        if (!RESULT_VERSION.equals(result.get("schemaVersion"))) fail();
        if (sourceIds == null || sourceIds.size() != 2 || sourceIds.stream().anyMatch(java.util.Objects::isNull)
                || new HashSet<>(sourceIds).size() != 2) fail();
        validateIdeas(list(result.get("ideas")), true, sourceIds);
    }

    private void validateIdeas(List<?> ideas, boolean bound, List<UUID> sourceIds) {
        if (ideas.size() != 4) fail();
        for (int i = 0; i < ideas.size(); i++) {
            Map<String, Object> idea = map(ideas.get(i));
            String type = text(idea.get("type"));
            if (i < 2) {
                if (!"TOPIC_STYLE_TRANSFER".equals(type)) fail();
                if (bound) {
                    exact(idea, BOUND_TRANSFER_KEYS);
                    if (!sourceIds.get(i).equals(uuid(idea.get("topicSourceId"))) || !sourceIds.get(1 - i).equals(uuid(idea.get("styleSourceId")))) fail();
                } else exact(idea, TRANSFER_KEYS);
                for (String key : List.of("title", "direction", "explanation", "productionExample", "hookExample", "derivationSummary")) text(idea.get(key));
            } else if (i == 2) {
                if (!"FRAMEWORK_APPLICATION".equals(type)) fail();
                exact(idea, FRAMEWORK_KEYS);
                for (String key : List.of("title", "direction", "frameworkExplanation", "expansionExplanation", "expansionExample", "derivationSummary")) text(idea.get(key));
                Map<String, Object> apps = map(idea.get("sourceApplications")); exact(apps, Set.of("a", "b")); text(apps.get("a")); text(apps.get("b"));
                Map<String, Object> content = map(idea.get("contentExample")); exact(content, Set.of("title", "developmentExplanation")); text(content.get("title")); text(content.get("developmentExplanation"));
            } else {
                if (!"FORMAT_CREATION".equals(type)) fail();
                exact(idea, FORMAT_KEYS);
                for (String key : List.of("title", "direction", "sourcePrincipleExplanation", "newFormatExplanation", "sharedDevelopmentExplanation", "hookExample", "derivationSummary")) text(idea.get(key));
                List<?> examples = list(idea.get("applicationExamples")); if (examples.size() != 4) fail(); examples.forEach(this::text);
            }
        }
    }

    private List<UUID> uuids(Object value, int expected) {
        List<?> values = list(value); if (values.size() != expected) fail();
        List<UUID> ids = values.stream().map(this::uuid).toList();
        if (new HashSet<>(ids).size() != ids.size()) fail();
        return ids;
    }
    @SuppressWarnings("unchecked") private Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?> raw) || raw.keySet().stream().anyMatch(k -> !(k instanceof String))) { fail(); }
        return (Map<String, Object>) value;
    }
    private List<?> list(Object value) { if (value instanceof List<?> values) return values; fail(); return List.of(); }
    private UUID uuid(Object value) {
        if (value instanceof UUID id) return id;
        if (!(value instanceof String raw) || !raw.matches("(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")) { fail(); return null; }
        try { return UUID.fromString(raw); } catch (RuntimeException e) { fail(); return null; }
    }
    private String text(Object value) { if (value instanceof String s && StringUtils.hasText(s)) return s; fail(); return ""; }
    private void exact(Map<String, Object> value, Set<String> keys) { if (!keys.equals(value.keySet())) fail(); }
    private void fail() { throw new IllegalArgumentException("reference ideation contract is invalid"); }
}

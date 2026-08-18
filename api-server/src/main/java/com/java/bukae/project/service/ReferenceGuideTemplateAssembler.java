package com.java.bukae.project.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.ReferenceAnalysis;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Maps the canonical Backend result to the existing AI renderer envelope.
 * This is an internal preparation payload and is never a public response DTO.
 */
@Service
public class ReferenceGuideTemplateAssembler {

    private static final String TEMPLATE_SCHEMA = "reference_template.v1";
    private static final int MAX_GENERATION_CONTEXT_BYTES = 12_000;

    private final ObjectMapper objectMapper;
    private final ReferenceAnalysisV2CanonicalResultValidator validator;

    public ReferenceGuideTemplateAssembler(ObjectMapper objectMapper) {
        this(objectMapper, new ReferenceAnalysisV2CanonicalResultValidator());
    }

    @Autowired
    public ReferenceGuideTemplateAssembler(
            ObjectMapper objectMapper,
            ReferenceAnalysisV2CanonicalResultValidator validator
    ) {
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    public Map<String, Object> assemble(UUID referenceAnalysisId, ReferenceAnalysis referenceAnalysis) {
        if (referenceAnalysis == null) {
            throw invalid("reference analysis가 필요합니다.");
        }
        return assemble(
                referenceAnalysisId,
                referenceAnalysis.getResultPayload(),
                referenceAnalysis.getPlatform(),
                referenceAnalysis.getPlatformVideoId(),
                referenceAnalysis.getDurationSec());
    }

    public boolean isV2Compatible(ReferenceAnalysis referenceAnalysis) {
        if (referenceAnalysis == null
                || referenceAnalysis.getDurationSec() == null
                || referenceAnalysis.getResultPayload() == null) {
            return false;
        }
        try {
            validator.validate(referenceAnalysis.getResultPayload(), referenceAnalysis.getDurationSec());
            return true;
        } catch (RuntimeException invalidV2Result) {
            return false;
        }
    }

    /**
     * Kept as a small adapter for focused callers. Canonical results do not
     * contain source metadata, so callers using this overload must provide it
     * in a source object; production Backend uses the ReferenceAnalysis overload.
     */
    public Map<String, Object> assemble(UUID referenceAnalysisId, Map<String, Object> resultPayload) {
        Map<String, Object> source = objectMap(resultPayload != null ? resultPayload.get("source") : null);
        return assemble(
                referenceAnalysisId,
                resultPayload,
                string(source.get("platform"), "source.platform"),
                string(source.get("platformVideoId"), "source.platformVideoId"),
                canonicalDuration(source.get("durationSec"), "source.durationSec"));
    }

    public Map<String, Object> assemble(
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            String platform,
            String platformVideoId,
            BigDecimal durationSec
    ) {
        if (referenceAnalysisId == null) {
            throw invalid("referenceAnalysisId가 필요합니다.");
        }
        validator.validate(resultPayload, durationSec);
        if (!StringUtils.hasText(platform) || !StringUtils.hasText(platformVideoId)
                || durationSec == null) {
            throw invalid("reference source metadata가 올바르지 않습니다.");
        }

        List<Map<String, Object>> transcriptSegments = objectList(resultPayload.get("transcriptSegments"));
        Map<String, Map<String, Object>> transcriptById = new LinkedHashMap<>();
        for (Map<String, Object> transcript : transcriptSegments) {
            transcriptById.put((String) transcript.get("id"), transcript);
        }

        List<Map<String, Object>> stages = objectList(resultPayload.get("frameworkStages"));
        List<Map<String, Object>> canonicalScenes = objectList(resultPayload.get("scenes"));
        Map<String, Map<String, Object>> scenesById = new LinkedHashMap<>();
        for (Map<String, Object> scene : canonicalScenes) {
            scenesById.put((String) scene.get("id"), scene);
        }
        List<Map<String, Object>> scenes = new ArrayList<>();
        int sceneNumber = 1;
        for (Map<String, Object> stage : stages) {
            List<String> transcriptSegmentIds = stringList(stage.get("transcriptSegmentIds"));
            List<String> transcriptTexts = new ArrayList<>();
            for (String transcriptSegmentId : transcriptSegmentIds) {
                Map<String, Object> transcript = transcriptById.get(transcriptSegmentId);
                if (transcript == null || !StringUtils.hasText((String) transcript.get("text"))) {
                    throw invalid("frameworkStage transcript mapping이 올바르지 않습니다.");
                }
                transcriptTexts.add(((String) transcript.get("text")).trim());
            }
            String subtitle = String.join(" ", transcriptTexts);
            for (String sceneId : stringList(stage.get("sceneIds"))) {
                Map<String, Object> canonicalScene = scenesById.get(sceneId);
                if (canonicalScene == null) {
                    throw invalid("frameworkStage scene mapping이 올바르지 않습니다.");
                }
                Map<String, Object> displayScene = new LinkedHashMap<>();
                displayScene.put("sceneId", canonicalScene.get("id"));
                displayScene.put("sceneNumber", sceneNumber++);
                displayScene.put("timeRange", String.format(
                        Locale.ROOT,
                        "%ss-%ss",
                        formatTimestamp(canonicalScene.get("startSec")),
                        formatTimestamp(canonicalScene.get("endSec"))));
                displayScene.put("role", stage.get("role"));
                displayScene.put("subtitle", subtitle);
                displayScene.put("spokenTranscript", "");
                displayScene.put("scriptSource", "subtitle");
                displayScene.put("visualSummary", canonicalScene.get("visibleContent"));
                displayScene.put("transition", defaultTransition());
                displayScene.put("slotIds", List.of());
                scenes.add(displayScene);
            }
        }

        Map<String, Object> displayFramework = new LinkedHashMap<>();
        displayFramework.put("scenes", List.copyOf(scenes));

        Map<String, Object> fixedOverlayNote = new LinkedHashMap<>();
        fixedOverlayNote.put("cardRole", "");
        fixedOverlayNote.put("editingGuidance", "");
        fixedOverlayNote.put("sourceSpecificElements", List.of());

        Map<String, Object> source = new LinkedHashMap<>();
        source.put("platform", platform);
        source.put("platformVideoId", platformVideoId);
        source.put("durationSec", durationSec);

        Map<String, Object> generationContext = new LinkedHashMap<>();
        generationContext.put("version", TEMPLATE_SCHEMA);
        generationContext.put("templateIntent", "preserve_reference_subtitle_and_scene_flow_with_user_replacements");
        generationContext.put("scriptSourceChoice", "subtitle");
        generationContext.put("source", source);
        generationContext.put("videoSummary", copyObject(resultPayload.get("videoSummary")));
        generationContext.put("overallStyle", copyObject(resultPayload.get("overallStyle")));
        generationContext.put("exportPrompt", resultPayload.get("exportPrompt"));
        generationContext.put("stageCount", stages.size());
        generationContext.put("transcriptSegmentCount", transcriptSegments.size());
        assertContextSize(generationContext);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("contractVersion", TEMPLATE_SCHEMA);
        envelope.put("displayFramework", displayFramework);
        envelope.put("slots", List.of());
        envelope.put("sourceMappings", List.of());
        envelope.put("replacementDirectives", List.of());
        envelope.put("sceneAdaptationDrafts", List.of());
        envelope.put("adaptedScenes", List.of());
        envelope.put("fixedOverlayNote", fixedOverlayNote);
        envelope.put("generationContext", generationContext);
        return envelope;
    }

    private Map<String, Object> defaultTransition() {
        Map<String, Object> transition = new LinkedHashMap<>();
        transition.put("type", "unknown");
        transition.put("label", "전환 방식 판단 불가");
        transition.put("evidence", "");
        transition.put("confidence", 0.0d);
        return transition;
    }

    public Map<String, Object> assemble(
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            String platform,
            String platformVideoId,
            Double durationSec
    ) {
        return assemble(referenceAnalysisId, resultPayload, platform, platformVideoId,
                canonicalDuration(durationSec, "durationSec"));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> objectList(Object value) {
        if (!(value instanceof List<?> list)) {
            throw invalid("reference result array가 필요합니다.");
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw invalid("reference result object가 필요합니다.");
            }
            result.add((Map<String, Object>) map);
        }
        return result;
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            throw invalid("transcriptSegmentIds array가 필요합니다.");
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String text) || !StringUtils.hasText(text)) {
                throw invalid("transcriptSegmentIds에는 nonblank 문자열만 허용됩니다.");
            }
            result.add(text);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            throw invalid("source metadata가 필요합니다.");
        }
        return (Map<String, Object>) map;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> copyObject(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            throw invalid("generationContext object가 필요합니다.");
        }
        return new LinkedHashMap<>((Map<String, Object>) map);
    }

    private String string(Object value, String field) {
        if (!(value instanceof String text) || !StringUtils.hasText(text)) {
            throw invalid(field + "가 필요합니다.");
        }
        return text;
    }

    private BigDecimal canonicalDuration(Object value, String field) {
        try {
            return ReferenceDurationCanonicalizer.validateCanonical(value);
        } catch (ReferenceDurationContractException exception) {
            throw invalid(field + "가 필요합니다.");
        }
    }

    private String formatTimestamp(Object value) {
        try {
            return ReferenceDurationCanonicalizer.decimal(value)
                    .setScale(3, RoundingMode.UNNECESSARY)
                    .toPlainString();
        } catch (ArithmeticException | ReferenceDurationContractException exception) {
            throw invalid("timestamp는 최대 3자리 소수여야 합니다.");
        }
    }

    private void assertContextSize(Map<String, Object> context) {
        try {
            byte[] bytes = objectMapper.copy()
                    .disable(SerializationFeature.INDENT_OUTPUT)
                    .writeValueAsBytes(context);
            if (bytes.length > MAX_GENERATION_CONTEXT_BYTES) {
                throw invalid("generationContext가 12,000 UTF-8 bytes를 초과합니다.");
            }
        } catch (JsonProcessingException exception) {
            throw invalid("generationContext를 deterministic JSON으로 만들 수 없습니다.");
        }
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.REFERENCE_TEMPLATE_INVALID, message);
    }
}

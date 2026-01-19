package com.java.bukae.external.aliexpress.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * 알리익스프레스 카테고리 메타데이터 서비스
 * - Gemini AI를 활용하여 카테고리명의 한국어 번역 및 설명/예시(메타데이터)를 자동 생성합니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AliCategoryMetadataService {

    private final GeminiProcessor geminiProcessor;
    private final AliCategoryRepository aliCategoryRepository;
    private final ObjectMapper objectMapper;

    private final AtomicBoolean isRunning = new AtomicBoolean(false);

    @Value("${gemini.api.key}")
    private String geminiApiKey;

    @Value("${gemini.model.id}")
    private String geminiModelId;

    // 데이터 강화가 불필요한 키워드 필터
    private static final List<String> BLACKLIST_KEYWORDS = List.of(
            "test", "link", "payment", "deposit", "vip", "sample", "postage", "shipping cost", "difference",
            "uncategorized", "temporary", "placeholder", "admin only");

    private static final List<String> BLACKLIST_PHRASES = List.of(
            "special category", "other category", "size chart", "testing only", "do not buy");

    /**
     * 부족한 카테고리 데이터를 Gemini AI를 통해 보강합니다. (번역 및 설명 생성)
     * 이 작업은 오래 걸리므로 비동기 호출을 권장합니다.
     *
     * @param allCategories 전체 카테고리 캐시 (부모 카테고리 참조용)
     * @return 변경된(업데이트된) 카테고리 목록
     */
    public List<AliCategory> updateMissingMetadata(List<AliCategory> allCategories) {
        if (!isRunning.compareAndSet(false, true)) {
            log.warn("⚠️ [메타데이터 서비스] 이미 작업이 진행 중입니다.");
            return List.of();
        }

        List<AliCategory> updatedList = new ArrayList<>();

        try {
            // 강화 대상 필터링 (번역 또는 메타데이터 누락 항목)
            List<AliCategory> targets = allCategories.stream()
                    .filter(c -> {
                        boolean needTrans = c.getCategoryNameKo() == null || c.getCategoryNameKo().isBlank();
                        boolean needMeta = c.getDescriptionKo() == null || c.getDescriptionKo().isBlank();

                        String lower = c.getCategoryName().toLowerCase();
                        boolean isBlacklisted = BLACKLIST_KEYWORDS.stream().anyMatch(lower::contains)
                                || BLACKLIST_PHRASES.stream().anyMatch(lower::contains);

                        return !isBlacklisted && (needTrans || needMeta);
                    })
                    .collect(Collectors.toList());

            if (targets.isEmpty()) {
                return List.of();
            }

            log.info("🤖 [메타데이터 서비스] 데이터 강화 작업을 시작합니다. 대상: {}건", targets.size());

            // 빠른 조회를 위해 ID 맵 생성
            Map<Long, AliCategory> categoryMap = allCategories.stream()
                    .collect(Collectors.toMap(AliCategory::getCategoryId, c -> c, (a, b) -> a));

            int count = 0;
            List<AliCategory> buffer = new ArrayList<>();

            for (AliCategory category : targets) {
                try {
                    boolean isUpdated = false;

                    // 1. 번역 로직
                    if (category.getCategoryNameKo() == null || category.getCategoryNameKo().isBlank()) {
                        String translated = translateCategoryName(category.getCategoryName());
                        category.setCategoryNameKo(translated);
                        isUpdated = true;
                        Thread.sleep(500); // API 호출 제한 고려
                    }

                    // 2. 메타데이터 생성 로직
                    if (category.getDescriptionKo() == null || category.getDescriptionKo().isBlank()) {
                        enrichMetadata(category, categoryMap);
                        isUpdated = true;
                        Thread.sleep(1500); // API 호출 제한 고려
                    }

                    if (isUpdated) {
                        buffer.add(category);
                        updatedList.add(category);
                        count++;
                    }

                    // 일괄 업데이트 (10건 단위)
                    if (buffer.size() >= 10) {
                        aliCategoryRepository.saveAll(buffer);
                        buffer.clear();
                        log.info("   ... [메타데이터] 진행률: {}/{}", count, targets.size());
                    }

                } catch (Exception e) {
                    log.warn("   ⚠️ [메타데이터 실패] ID {}: {}", category.getCategoryId(), e.getMessage());
                }
            }
            if (!buffer.isEmpty()) {
                aliCategoryRepository.saveAll(buffer);
            }

            log.info("✅ [메타데이터 서비스] 작업 완료. {}건 업데이트됨.", updatedList.size());

        } finally {
            isRunning.set(false);
        }

        return updatedList;
    }

    private void enrichMetadata(AliCategory category, Map<Long, AliCategory> categoryMap) throws Exception {
        String parentContext = "";
        if (category.getParentCategoryId() != null && category.getParentCategoryId() > 0) {
            AliCategory parent = categoryMap.get(category.getParentCategoryId());
            if (parent != null) {
                parentContext = " (Parent: " + parent.getCategoryName() + ")";
            }
        }

        String prompt = """
                You are an E-commerce Category Manager.
                Refine the category metadata for semantic search.

                Category: "%s"%s

                1. descriptionKo: Write a concise definition of what products belong here in Korean (1 sentence).
                2. examplesKo: List 3-5 representative product keywords in Korean.

                Output JSON:
                {
                  "descriptionKo": "...",
                  "examplesKo": "..."
                }
                """
                .formatted(category.getCategoryName(), parentContext);

        String jsonText = callGeminiMetadata(prompt);
        var node = objectMapper.readTree(geminiProcessor.extractJsonObject(jsonText));

        if (node.has("descriptionKo"))
            category.setDescriptionKo(node.get("descriptionKo").asText());
        if (node.has("examplesKo"))
            category.setExamplesKo(node.get("examplesKo").asText());
    }

    private String callGeminiMetadata(String prompt) {
        GeminiRequest request = GeminiRequest.builder()
                .contents(List.of(
                        GeminiRequest.Content.builder()
                                .parts(List.of(GeminiRequest.Part.fromText(prompt)))
                                .build()))
                .generationConfig(GeminiRequest.GenerationConfig.builder()
                        .responseMimeType("application/json")
                        .temperature(0.1f)
                        .build())
                .build();

        var response = geminiProcessor.sendRequest(request, geminiApiKey,
                "https://generativelanguage.googleapis.com/v1beta/models/" + geminiModelId + ":generateContent",
                "Metadata Gen");

        if (response != null && !response.getCandidates().isEmpty()
                && !response.getCandidates().get(0).getContent().getParts().isEmpty()) {
            return response.getCandidates().get(0).getContent().getParts().get(0).getText();
        }
        throw new RuntimeException("Gemini 응답이 비어있습니다.");
    }

    private String translateCategoryName(String enName) {
        try {
            String prompt = String.format(
                    "Translate the following e-commerce category name into Korean naturally. Output ONLY the Korean word.\n\nInput: %s\nOutput:",
                    enName);

            GeminiRequest request = GeminiRequest.builder()
                    .contents(List.of(
                            GeminiRequest.Content.builder()
                                    .parts(List.of(GeminiRequest.Part.fromText(prompt)))
                                    .build()))
                    .build();

            var response = geminiProcessor.sendRequest(request, geminiApiKey,
                    "https://generativelanguage.googleapis.com/v1beta/models/" + geminiModelId + ":generateContent",
                    "Category Translation");

            if (response != null && !response.getCandidates().isEmpty()) {
                String text = response.getCandidates().get(0).getContent().getParts().get(0).getText().trim();
                return text.replace("Input:", "").replace("Output:", "").trim();
            }
        } catch (Exception e) {
            log.warn("⚠️ [번역 실패] '{}' 번역 실패: {}", enName, e.getMessage());
        }
        return enName;
    }
}

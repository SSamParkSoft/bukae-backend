package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.aliexpress.service.AliCategoryVectorService.ScoredCategoryResult;
import com.java.bukae.external.gemini.dto.GeminiEmbeddingRequest;
import com.java.bukae.external.gemini.dto.GeminiEmbeddingResponse;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.external.gemini.strategy.AliExpressStrategy;
import com.java.bukae.external.gemini.strategy.AnalysisContext;
import com.java.bukae.external.gemini.strategy.ShoppingPlatform;
import com.java.bukae.external.gemini.strategy.ShoppingStrategy;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.dto.aliexpress.AliSearchRawItem;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * <h2>Gemini 쇼핑 클라이언트</h2>
 * <p>
 * 쇼핑몰 데이터 분석, 상품 필터링, 검색 의도 파악 등
 * <b>커머스 도메인</b>에 특화된 AI 기능을 제공합니다.
 * </p>
 */
@Slf4j
@Service
public class GeminiShoppingClient {

    private final GeminiProcessor processor;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String modelId;
    private final Executor apiExecutor;

    // [Refactor] 임베딩 모델 ID 상수화 (사용자 요청 반영: gemini-embedding-001)
    // [Refactor] 임베딩 모델 ID 상수화 (사용자 요청 반영: gemini-embedding-001)
    // DB에 저장된 "버전 식별자"입니다. 실제 API 호출 시에는 다를 수 있습니다.
    public static final String EMBEDDING_MODEL_ID = "gemini-embedding-001";

    // [OCP] 전략 패턴 적용
    private final Map<ShoppingPlatform, ShoppingStrategy> strategies;

    private static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
            new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_MEDIUM_AND_ABOVE"));

    public GeminiShoppingClient(
            GeminiProcessor processor,
            ObjectMapper objectMapper,
            List<ShoppingStrategy> strategies,
            @Value("${gemini.api.key}") String apiKey,
            @Value("${gemini.model.id}") String modelId,
            @Qualifier("apiExecutor") Executor apiExecutor) {
        this.processor = processor;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.modelId = modelId;
        this.apiExecutor = apiExecutor;

        // 전략 리스트를 Map으로 변환하여 빠른 조회 지원
        this.strategies = strategies.stream()
                .collect(Collectors.toMap(ShoppingStrategy::getPlatform, Function.identity()));
    }

    private String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
    }

    private String getEmbeddingApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent";
    }

    public String getEmbeddingModelId() {
        return EMBEDDING_MODEL_ID;
    }

    // =================================================================================
    // 1. 쇼핑몰 분석 전략 (Search Strategy - Delegated)
    // =================================================================================

    public SearchIntent analyzeCoupangStrategy(String userQuery) {
        ShoppingStrategy strategy = strategies.get(ShoppingPlatform.COUPANG);
        if (strategy == null) {
            throw new UnsupportedOperationException("Coupang 전략이 구현되지 않았습니다.");
        }

        return strategy.analyze(userQuery, AnalysisContext.empty());
    }

    public SearchIntent analyzeAliStrategy(String userQuery, List<ScoredCategoryResult> scoredCandidates) {
        ShoppingStrategy strategy = strategies.get(ShoppingPlatform.ALIEXPRESS);
        if (strategy == null) {
            throw new UnsupportedOperationException("AliExpress 전략이 구현되지 않았습니다.");
        }

        // Context에 후보군 전달
        AnalysisContext context = AnalysisContext.empty()
                .put(AliExpressStrategy.CONTEXT_KEY_CANDIDATES, scoredCandidates);

        return strategy.analyze(userQuery, context);
    }

    // =================================================================================
    // 2. 상품 필터링 (Relevance Filtering)
    // =================================================================================

    public List<AliSearchRawItem> filterRelevantItems(String userQuery, List<AliSearchRawItem> items) {
        if (items == null || items.isEmpty())
            return Collections.emptyList();

        log.info("🧠 [AI Filter] {}개 항목에 대해 의미론적 필터링(Re-ranking)을 요청합니다...", items.size());

        // [배치 처리] 토큰 제한 및 타임아웃 방지를 위해 항목 분할 처리
        List<List<AliSearchRawItem>> chunks = new ArrayList<>();
        int batchSize = 20;
        for (int i = 0; i < items.size(); i += batchSize) {
            chunks.add(items.subList(i, Math.min(items.size(), i + batchSize)));
        }

        log.info("🧠 [AI Filter] {}개 항목을 {}개 배처로 나누어 병렬 처리합니다...", items.size(), chunks.size());

        List<CompletableFuture<List<Long>>> futures = chunks.stream()
                .map(chunk -> CompletableFuture.supplyAsync(() -> processFilterBatch(userQuery, chunk), apiExecutor))
                .collect(Collectors.toList());

        List<Long> allValidIds = futures.stream()
                .map(CompletableFuture::join)
                .flatMap(List::stream)
                .collect(Collectors.toList());

        // 반환 타입에 맞춰 객체 리스트 필터링 반환
        return items.stream()
                .filter(item -> allValidIds.contains(item.getProductId()))
                .collect(Collectors.toList());
    }

    private List<Long> processFilterBatch(String userQuery, List<AliSearchRawItem> batchItems) {
        if (batchItems.isEmpty())
            return Collections.emptyList();

        StringBuilder itemListBuilder = new StringBuilder();
        for (AliSearchRawItem item : batchItems) {
            String title = item.getProductTitle();
            if (title != null && title.length() > 100) {
                title = title.substring(0, 100) + "...";
            }
            itemListBuilder.append(String.format("- [%d] %s\n", item.getProductId(), title));
        }

        String itemListStr = itemListBuilder.toString();

        String prompt = """
                당신의 임무는 사용자의 검색어와 상품 제목 목록을 보고, 사용자가 원하는 상품들만 남기는 것입니다.

                ### 🔎 사용자 검색어: "%s"

                ---

                ## 📥 검수할 상품 목록
                %s

                ---

                ## 📤 출력 형식 (JSON ONLY)
                {
                  "validIds": [123456, 789012]
                }

                ⚠️ 설명, 이유, 텍스트 출력 금지
                ⚠️ JSON 외의 문자는 절대 출력하지 마십시오
                """
                .formatted(userQuery, itemListStr);

        try {
            String jsonText = callGeminiText(prompt, true, 1.0f);

            if (jsonText == null || jsonText.isBlank()) {
                log.warn("⚠️ [AI 배치] 빈 응답 반환 (대체 처리: 현재 배치 {}개 전체 허용)", batchItems.size());
                return batchItems.stream().map(AliSearchRawItem::getProductId)
                        .collect(Collectors.toList());
            }

            String json = processor.extractJsonObject(jsonText);
            JsonNode root = objectMapper.readTree(json);
            List<Long> batchValidIds = new ArrayList<>();
            if (root.has("validIds") && root.get("validIds").isArray()) {
                root.get("validIds").forEach(node -> batchValidIds.add(node.asLong()));
            }
            return batchValidIds;

        } catch (Exception e) {
            log.warn("⚠️ [AI 배치] 오류 발생 (대체 처리: 현재 배치 {}개 전체 허용): {}", batchItems.size(), e.getMessage());
            return batchItems.stream().map(AliSearchRawItem::getProductId)
                    .collect(Collectors.toList());
        }
    }

    // =================================================================================
    // 3. 임베딩 생성 (Vector Embedding)
    // =================================================================================

    public GeminiEmbeddingResponse generateEmbedding(String text) {
        // [Refactor] 사용자 요청에 따라 gemini-embedding-001 모델 사용 및 차원 수 명시 (768)
        GeminiEmbeddingRequest request = GeminiEmbeddingRequest.builder()
                .model("models/gemini-embedding-001")
                .content(GeminiEmbeddingRequest.Content.fromText(text))
                .outputDimensionality(768) // 차원 수 고정
                .build();

        return processor.generateEmbedding(request, apiKey, getEmbeddingApiUrl());
    }

    // =================================================================================
    // Helper Methods
    // =================================================================================

    private String callGeminiText(String prompt, boolean isJson, float temperature) {
        GeminiRequest.GenerationConfig config = GeminiRequest.GenerationConfig.builder()
                .temperature(temperature)
                .responseMimeType(isJson ? "application/json" : "text/plain")
                .build();

        GeminiRequest request = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder()
                        .parts(List.of(GeminiRequest.Part.fromText(prompt)))
                        .build()))
                .generationConfig(config)
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        GeminiResponse response = processor.sendRequest(request, apiKey, getApiUrl(), "텍스트 생성 (Shopping)");

        try {
            if (response.getCandidates() == null || response.getCandidates().isEmpty())
                return "";
            return response.getCandidates().get(0).getContent().getParts().get(0).getText();
        } catch (Exception e) {
            log.warn("Gemini Response parsing warning: {}", e.getMessage());
            return "";
        }
    }
}

package com.java.bukae.external.gemini.strategy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.service.AliCategoryVectorService.ScoredCategoryResult;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import com.java.bukae.product.dto.SearchIntent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Component
public class AliExpressStrategy extends AbstractShoppingStrategy {

    public static final String CONTEXT_KEY_CANDIDATES = "candidates";

    public AliExpressStrategy(
            GeminiProcessor processor,
            ObjectMapper objectMapper,
            @Value("${gemini.api.key}") String apiKey,
            @Value("${gemini.model.id}") String modelId) {
        super(processor, objectMapper, apiKey, modelId);
    }

    @Override
    public ShoppingPlatform getPlatform() {
        return ShoppingPlatform.ALIEXPRESS;
    }

    @Override
    public SearchIntent analyze(String userQuery, AnalysisContext context) {
        log.info("🔍 [Strategy] AliExpress 전략 실행 (RAG): [{}]", userQuery);

        // 컨텍스트에서 후보군 추출
        List<ScoredCategoryResult> scoredCandidates = context.get(CONTEXT_KEY_CANDIDATES, List.class)
                .orElse(Collections.emptyList());

        // [점수 필터링] 신뢰도 점수가 낮은 후보군 제외 (노이즈 제거) - 선택 사항
        List<ScoredCategoryResult> candidates = scoredCandidates.stream()
                .sorted((s1, s2) -> Double.compare(s2.score(), s1.score()))
                .collect(Collectors.toList());

        // 후보군 텍스트 생성
        StringBuilder candidateStr = new StringBuilder();
        if (candidates.isEmpty()) {
            candidateStr.append("(후보군 없음 - AI 자체 판단으로 전환)");
        } else {
            for (ScoredCategoryResult r : candidates) {
                AliCategory c = r.category();
                double score = r.score();
                candidateStr
                        .append(String.format("- [ID: %d] %s (Score: %.2f)\n", c.getCategoryId(), c.getCategoryName(),
                                score));
            }
        }

        // 2. [Grounding] 외부 정보 검색 (Hybrid RAG)
        // 알리익스프레스에서 검색이 잘되는 '한국어 명칭'을 보강합니다.
        String groundingPrompt = """
                당신은 글로벌 쇼핑몰(AliExpress) 검색 전문가입니다.
                사용자 검색어: "%s"

                다음 정보를 구글 검색을 통해 파악하세요:
                1. 이 상품이 알리익스프레스에서 가장 잘 검색되는 **'한국어 명칭(Korean Keyword)'**은 무엇인가?
                2. 알리익스프레스에서 이 상품은 보통 어떤 **'카테고리'**로 분류되는가?

                결과만 간결하게 요약하세요.
                """.formatted(userQuery);

        String groundingResult = callGeminiWithGrounding(groundingPrompt, 0.4f);
        log.info("🌍 [Grounding] 알리 정보 확보: {}",
                groundingResult.replace("\n", " ").substring(0, Math.min(groundingResult.length(), 100)) + "...");

        String prompt = """
                당신의 임무는 아래 **[사용자 입력]**을 분석하여:
                1️⃣ 사용자 입력을 요구사항으로 생각해서 사용자가 필요로 하는 물건을 생각해서 키워드에 넣으세요.
                2️⃣ 제공된 카테고리 후보 중 단 하나를 선택하는 것입니다.
                키워드는 제일 유력한 키워드로 2개만 추출하세요.
                선택한 키워드의 보편적인 가격을 생각해서 보수적으로 minPrice, maxPrice를 KRW(대한민국 won)단위로 설정하세요.

                ### 🗣️ 사용자 입력 (User Input)
                "%s"
                ---

                ### 📋 후보 카테고리 목록 (Vector Search Results)
                %s

                ### 🌍 웹 검색 정보 (Grounding Context)
                %s

                **[판단 가이드]**
                - [후보 카테고리]에 정확한 매칭이 있다면 우선적으로 선택하세요.
                - 없다면 [웹 검색 정보]를 참고하여 가장 유사한 ID를 찾거나 경고를 남기세요.

                ---

                ### 출력 형식 (Strict JSON)
                {
                  "keywordsKo": ["Keyword1", "Keyword2"],
                  "selectedCategoryId": 123456,
                  "minPrice": null,
                  "maxPrice": null
                }
                """
                .formatted(userQuery, candidateStr.toString(), groundingResult);

        try {
            // [상세 로그] RAG 컨텍스트로 AI에게 제공된 카테고리 후보군
            String candidateLog = candidates.stream()
                    .map(r -> String.format("[%d] %s", r.category().getCategoryId(), r.category().getCategoryName()))
                    .collect(Collectors.joining(", "));
            log.info("🤖 [Gemini RAG] 사용자 검색어: '{}' -> AI에게 제공된 후보 카테고리 ({}개):\n{}", userQuery, candidates.size(),
                    candidateLog);

            String jsonText = callGeminiText(prompt, true, 1.0f, "AliExpress 분석 (RAG)");
            String json = processor.extractJsonObject(jsonText);
            JsonNode root = objectMapper.readTree(json);

            // [파싱] 한국어 키워드 추출
            List<String> keywords = new ArrayList<>();
            if (root.has("keywordsKo") && root.get("keywordsKo").isArray()) {
                root.get("keywordsKo").forEach(node -> keywords.add(node.asText()));
            }

            // Fallback
            if (keywords.isEmpty()) {
                log.warn("⚠️ [Ali AI] 키워드 추출 실패 -> 원문(User Query)으로 대체 처리");
                keywords.add(userQuery);
            }

            // 영문 키워드(keywordEn) 제거됨 - 한국어 검색 최적화

            log.info("🌐 [AI 추출] 식별된 키워드 목록: KR={}", keywords);

            List<Long> categoryIds = new ArrayList<>();
            // [단일 선택 전략] 검색 정확도를 위해 최적의 카테고리 1개만 선택
            if (root.has("selectedCategoryId")) {
                long id = root.path("selectedCategoryId").asLong(0L);
                if (id > 0)
                    categoryIds.add(id);
            } else if (root.has("selectedCategoryIds") && root.get("selectedCategoryIds").isArray()) {
                if (root.get("selectedCategoryIds").size() > 0) {
                    categoryIds.add(root.get("selectedCategoryIds").get(0).asLong());
                }
            }

            if (categoryIds.isEmpty()) {
                log.warn("⚠️ [Ali AI] 카테고리 선택 실패 (ID=0) -> 전체 검색 모드 (벡터 검색 실패 가능성)");
            }

            Integer minPrice = root.has("minPrice") && !root.get("minPrice").isNull() ? root.get("minPrice").asInt()
                    : null;
            Integer maxPrice = root.has("maxPrice") && !root.get("maxPrice").isNull() ? root.get("maxPrice").asInt()
                    : null;

            // [단순화] 프롬프트 복잡도 감소를 위해 부정/필수 키워드 전략 제외
            List<String> negativeKeywords = Collections.emptyList();
            List<String> mustHaveKeywords = Collections.emptyList();

            // [상세 로그] AI 분석 결과와 시스템 데이터 매핑
            String selectedNames = categoryIds.stream().map(id -> {
                return candidates.stream()
                        .filter(r -> r.category().getCategoryId().equals(id))
                        .findFirst()
                        .map(r -> String.format("[%d] %s", r.category().getCategoryId(),
                                r.category().getCategoryName()))
                        .orElseGet(() -> String.format("[%d] (후보군 외 ID)", id));
            }).collect(Collectors.joining(", "));

            log.info(
                    "🎯 [Ali AI] 최종 선택 결과 (Top-1):\n- 키워드(KR): {}\n- 선택 카테고리: {}\n- 가격범위: {} ~ {}",
                    keywords, selectedNames, minPrice, maxPrice);

            // [매핑] 키워드 구조 변환 (한국어 전용)
            List<SearchIntent.KeywordPair> pairs = keywords.stream()
                    .map(k -> new SearchIntent.KeywordPair(k, null)) // No EN keyword
                    .collect(Collectors.toList());

            return new SearchIntent(
                    keywords,
                    keywords.get(0), // Representative format
                    null, // No EN keyword
                    pairs,
                    "LAST_VOLUME_DESC", minPrice, maxPrice, null,
                    categoryIds, negativeKeywords, mustHaveKeywords);

        } catch (Exception e) {
            log.error("❌ [Strategy] AliExpress 분석 실패 -> Fallback 전환: {}", e.getMessage());
            return createFallbackIntent(userQuery);
        }
    }
}

package com.java.bukae.external.gemini.strategy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import com.java.bukae.product.dto.SearchIntent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class CoupangStrategy extends AbstractShoppingStrategy {

    public CoupangStrategy(
            GeminiProcessor processor,
            ObjectMapper objectMapper,
            @Value("${gemini.api.key}") String apiKey,
            @Value("${gemini.model.id}") String modelId) {
        super(processor, objectMapper, apiKey, modelId);
    }

    @Override
    public ShoppingPlatform getPlatform() {
        return ShoppingPlatform.COUPANG;
    }

    @Override
    public SearchIntent analyze(String userQuery, AnalysisContext context) {
        log.info("🔍 [Strategy] Coupang 전략 실행: [{}]", userQuery);

        // 1. [Grounding] 최신 트렌드/정보 검색
        // 사용자 검색어가 모호할 경우를 대비해 외부 정보를 먼저 수집합니다.
        String groundingPrompt = """
                당신은 E-Commerce 트렌드 분석가입니다.
                사용자가 입력한 검색어의 **'숨은 의도'**와 **'구체적인 상품명'**을 파악하기 위해 구글 검색을 수행하세요.

                - 검색어: "%s"

                **[분석 목표]**
                1. 이 검색어가 의미하는 구체적인 상품 카테고리나 모델명은 무엇인가?
                2. 최근(2024-2025) 커뮤니티나 SNS에서 추천하는 인기 브랜드/제품은?
                3. 함께 검색되는 연관 키워드(살림템, 꿀템 등)는?

                핵심 정보만 요약해서 답변하세요.
                """.formatted(userQuery);

        String groundingResult = callGeminiWithGrounding(groundingPrompt, 0.4f);
        log.info("🌍 [Grounding] 검색 결과 확보: {}",
                groundingResult.replace("\n", " ").substring(0, Math.min(groundingResult.length(), 100)) + "...");

        // 2. [Extraction] 키워드 추출 (with Context)
        String prompt = """
                당신은 '대한민국 2040 트렌드 세터'입니다.
                사용자의 요청과 **실시간 트렌드 정보(Grounding)**를 종합하여 **쿠팡(Coupang)**에서 검색할 최적의 **'한국어 키워드'**를 추출하세요.

                ### 🚨 사고 규칙 (Rules)
                1. **Grounding-Driven**: [트렌드 정보]에 언급된 구체적인 브랜드나 모델명이 있다면 적극적으로 키워드에 반영하세요.
                2. **키워드 단순화**: 검색 정확도를 위해 복잡한 문장보다는 **'명사형 키워드'** 위주로 추출하세요.
                3. **단일 키워드 전략**: API 요청 제한을 고려하여, 검색 의도를 모두 포괄하는 **'가장 대표적인 단 하나의 키워드'**만 추출하세요.
                4. **가격 및 정렬 제한 (중요)**:
                   - **사용자가 '가격(10만원 이하)'이나 '정렬(최저가)'을 직접 언급하지 않으면 무조건 `null`로 설정하세요.**
                   - AI가 임의로 판단하여 필터링하지 마세요. 쿠팡의 자체 랭킹을 신뢰합니다.
                5. **부정 키워드(Negative Keywords)**: 검색 결과에 자주 등판하는 '오답(Noise)'을 예측하여 추출하세요.
                   - 예: "노트북" -> ["파우치", "키스킨", "보호필름"]
                   - 예: "골프채" -> ["커버", "그립", "장갑", "티"]

                ### 🌍 실시간 트렌드 정보 (Grounding Context)
                %s

                ### 🗣️ 사용자 요청: "%s"

                ### 결과 출력 형식 (Strict JSON)
                {
                  "keywordPairs": [
                     {"kr": "대표 키워드 1개 (한국어)", "en": null}
                  ],
                  "sort": null,
                  "minPrice": null,
                  "maxPrice": null,
                  "aliCategoryIds": null,
                  "negativeKeywords": ["제외단어1", "제외단어2"]
                }
                """.formatted(groundingResult, userQuery);

        try {
            String jsonText = callGeminiText(prompt, true, 0.7f, "Coupang 분석");
            String json = processor.extractJsonObject(jsonText);
            return objectMapper.readValue(json, SearchIntent.class);
        } catch (Exception e) {
            log.error("❌ [Strategy] Coupang 분석 실패 -> Fallback 전환: {}", e.getMessage());
            return createFallbackIntent(userQuery);
        }
    }
}

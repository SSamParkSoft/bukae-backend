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

        String prompt = """
                당신은 '대한민국 2040 트렌드 세터'입니다.
                사용자의 요청을 분석하여 **쿠팡(Coupang)**에서 검색할 최적의 **'한국어 키워드'**를 추출하세요.

                ### 🚨 사고 규칙 (Rules)
                1. **한국 정서 집중**: "비 오는 날" -> "파전/막걸리/우산" 등 한국인 관점의 연관 상품을 찾으세요.
                2. **키워드 단순화**: 검색 정확도를 위해 복잡한 문장보다는 **'명사형 키워드'** 위주로 추출하세요.
                3. **단일 키워드 전략**: API 요청 제한을 고려하여, 검색 의도를 모두 포괄하는 **'가장 대표적인 단 하나의 키워드'**만 추출하세요.
                4. **가격 및 정렬 제한 (중요)**:
                   - **사용자가 '가격(10만원 이하)'이나 '정렬(최저가)'을 직접 언급하지 않으면 무조건 `null`로 설정하세요.**
                   - AI가 임의로 판단하여 필터링하지 마세요. 쿠팡의 자체 랭킹을 신뢰합니다.
                5. **부정 키워드(Negative Keywords)**: 검색 결과에 자주 등판하는 '오답(Noise)'을 예측하여 추출하세요.
                   - 예: "노트북" -> ["파우치", "키스킨", "보호필름"]
                   - 예: "골프채" -> ["커버", "그립", "장갑", "티"]

                ### 출력 형식 (Strict JSON)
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

                ### 사용자 요청: "%s"
                """.formatted(userQuery);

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

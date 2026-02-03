package com.java.bukae.external.gemini.service;

import com.java.bukae.config.GeminiConfig;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.aliexpress.AliExpressProductResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * <h2>Gemini Grounding 서비스</h2>
 * <p>
 * Google Search Grounding 기능을 활용하여 최신 상품 정보, 트렌드, 상세 스펙 등을 검색하고
 * AI에게 문맥(Context)을 제공하는 역할을 합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GeminiGroundingService {

        private final GeminiProcessor processor;
        private final GeminiConfig geminiConfig;

        private static final float TEMP_BALANCED = 0.5f;

        /**
         * <b>[상품 정보 보강]</b>
         * <p>
         * 사용자 입력이 부족할 경우, Google Search Grounding을 통해 최신/상세 상품 정보를 검색하여 요약합니다.
         * </p>
         *
         * <p>
         * <b>Caching:</b> 반복적인 API 호출 방지를 위해 상품 ID 기준으로 20분간 캐싱합니다.
         * </p>
         */
        @org.springframework.cache.annotation.Cacheable(value = "groundingSearch", key = "#product.productId()", condition = "#product != null")
        public String searchProductInfo(ProductResponse product, String fallbackTopic) {
                String query;
                String extraContext = "";

                if (product != null) {
                        // 정확도를 높이기 위해 '쇼핑몰 + 상품명 + 상품ID' 조합
                        query = String.format("%s %s %s", product.getMallName(), product.title(), product.productId());

                        StringBuilder contextBuilder = new StringBuilder();
                        contextBuilder.append(String.format("""
                                        [상품 기본 정보]
                                        - 상품명: %s
                                        - 가격: %s %s
                                        - 쇼핑몰: %s
                                        """, product.title(), product.salePrice(), product.getCurrency(),
                                        product.getMallName()));

                        // 알리익스프레스 특화 정보 추가
                        if (product instanceof AliExpressProductResponse ali) {
                                contextBuilder.append(String.format("""
                                                - 평점: %.1f / 5.0
                                                - 누적 판매량: %d+
                                                - 할인율: %s
                                                - 상점명: %s
                                                """,
                                                ali.getRating(),
                                                ali.getSalesVolume(),
                                                ali.getDiscountRate(),
                                                ali.getShopName()));
                        }

                        extraContext = contextBuilder.toString();
                } else {
                        query = fallbackTopic;
                }

                String taskName = "상품 정보 검색 (Grounding)";
                log.info("🔍 [Grounding] 검색어: {}", query);

                try {
                        // Grounding Tool 설정
                        GeminiRequest.Tool googleSearchTool = GeminiRequest.Tool.builder()
                                        .googleSearch(java.util.Collections.emptyMap())
                                        .build();

                        String prompt = """
                                        당신은 **'전문 상품 리뷰어'**입니다. 다음 상품에 대해 Google 검색을 수행하고,
                                        대본 작성에 도움이 될 만한 **핵심 특징, 장점(Pros), 단점(Cons), 가격대, 사용자 반응**을 요약하세요.

                                        - 검색어: %s
                                        - [참고용 상품 데이터]:
                                        %s

                                        - 출력 형식: 글머리 기호(Bullet points)로 핵심만 간결하게 요약.
                                        """.formatted(query, extraContext);

                        GeminiRequest requestBody = GeminiRequest.builder()
                                        .contents(List.of(
                                                        GeminiRequest.Content.builder()
                                                                        .parts(List.of(GeminiRequest.Part
                                                                                        .fromText(prompt)))
                                                                        .build()))
                                        .tools(List.of(googleSearchTool)) // Google Search 활성화
                                        .generationConfig(GeminiRequest.GenerationConfig.builder()
                                                        .temperature(TEMP_BALANCED)
                                                        .build())
                                        // Grounding은 검색 결과에 민감한 키워드가 포함될 수 있으므로 완화된 정책 사용
                                        .safetySettings(GeminiConfig.RELAXED_SAFETY_SETTINGS)
                                        .build();

                        String result = processor.extractTextFromResponse(
                                        processor.sendRequest(requestBody, geminiConfig.getApi().getKey(),
                                                        geminiConfig.getGenerateContentUrl(), taskName));

                        log.info("🔍 [Grounding] 검색 결과 요약:\n{}", result);
                        return result;

                } catch (Exception e) {
                        log.warn("⚠️ [Grounding] 검색 실패: {}", e.getMessage());
                        return "(검색 결과 없음 - 기본 정보로 진행)";
                }
        }
}

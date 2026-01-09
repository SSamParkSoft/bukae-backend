package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.*;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.external.aliexpress.AliExpressClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * <h2>알리익스프레스 어댑터 (AliExpress Adapter)</h2>
 * <p>
 * 도메인 계층의 검색 의도(SearchIntent)를 알리익스프레스 외부 인프라 서비스 요청으로 변환하고,
 * 응답을 표준 {@link ProductResponse} 포맷으로 정규화하는 역할을 수행합니다.
 * </p>
 *
 * <h3>주요 특징</h3>
 * <ul>
 * <li><b>언어 처리:</b> 알리익스프레스 검색 품질을 위해 영어 키워드를 우선 사용합니다.</li>
 * <li><b>격리:</b> 외부 서비스 호출 실패 시 빈 리스트를 반환하여 전체 검색 장애를 방지합니다.</li>
 * <li><b>데이터 정제:</b> 평점, 가격, 이미지 URL 등의 원시 데이터를 서비스 규격에 맞게 파싱합니다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;
    private static final String MALL_NAME = "AliExpress";
    private static final double RATING_FACTOR = 20.0;

    /**
     * 알리익스프레스 상품 검색을 수행합니다.
     *
     * @param intent         검색 의도 객체 (키워드, 정렬 등 포함)
     * @param userTrackingId 사용자별 제휴 트래킹 ID (필수 아님)
     * @return 표준화된 상품 목록 (오류 발생 시 빈 리스트)
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // 1. 검색 키워드 유효성 검사 (다중 키워드 전략 지원)
        boolean hasEnglishKeyword = intent.englishKeyword() != null && !intent.englishKeyword().isBlank();
        boolean hasLegacyKeywords = !CollectionUtils.isEmpty(intent.keywords());

        if (!hasEnglishKeyword && !hasLegacyKeywords) {
            log.warn("⚠️ [AliExpress Adapter] 검색 키워드가 없어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            // 2. 외부 API 호출 (Intent 객체를 통째로 전달하여 호환성 해결)
            AliSearchRawResponse raw = aliExpressClient.fetchFromAliApi(intent, userTrackingId);
            List<AliSearchRawItem> finalItems = (raw != null) ? raw.getProducts() : Collections.emptyList();
            boolean originalEmpty = finalItems.isEmpty();

            // [Client-Side Filtering]
            // API가 카테고리 필터를 무시하고 관련성 낮은 상품(예: 가방, 차량용품)을 반환하는 경우를 방지하기 위해 2차 검증 수행
            if (!originalEmpty && intent.aliCategoryIds() != null && !intent.aliCategoryIds().isEmpty()) {
                List<AliSearchRawItem> filteredItems = finalItems.stream()
                        .filter(item -> {
                            if (item.getFirstLevelCategoryId() == null)
                                return true; // 카테고리 정보 없으면 관대하게 허용
                            return intent.aliCategoryIds().contains(item.getFirstLevelCategoryId());
                        })
                        .collect(Collectors.toList());

                if (filteredItems.size() < finalItems.size()) {
                    log.info("🧹 [Ali Filter] 카테고리 불일치 상품 {}건 제거 (Target: {})",
                            finalItems.size() - filteredItems.size(), intent.aliCategoryIds());
                }

                if (filteredItems.isEmpty()) {
                    log.warn("⚠️ [AliExpress Adapter] 요청 카테고리({})와 일치하는 상품이 없어 모두 필터링되었습니다. (Bags/Accessories 방지)",
                            intent.aliCategoryIds());
                    // 여기서 Fallback(카테고리 제거 재검색)을 하지 않습니다. 재검색하면 아까 제거한 오답들이 다시 나옵니다.
                }

                finalItems = filteredItems;
            }

            if (originalEmpty) {
                // [Fallback Strategy] 카테고리 필터가 너무 강력하여 결과가 없는 경우 -> 카테고리 제거 후 재시도
                // (단, '원래부터' 비어있던 경우에만 수행. 필터링으로 비워진 경우는 수행하지 않음)
                if (intent.aliCategoryIds() != null && !intent.aliCategoryIds().isEmpty()) {
                    log.warn("⚠️ [AliExpress Adapter] 카테고리 필터링({}) 결과 없음 -> 전체 카테고리로 재시도합니다.", intent.aliCategoryIds());
                    SearchIntent fallbackIntent = new SearchIntent(
                            intent.keywords(), intent.koreanKeyword(), intent.englishKeyword(),
                            intent.keywordPairs(), intent.sort(), intent.minPrice(), intent.maxPrice(),
                            intent.pageSize(), null);
                    raw = aliExpressClient.fetchFromAliApi(fallbackIntent, userTrackingId);
                    finalItems = (raw != null) ? raw.getProducts() : Collections.emptyList();
                }
            }

            if (finalItems.isEmpty()) {
                return Collections.emptyList();
            }

            // 3. 도메인 공통 응답 객체로 변환
            return finalItems.stream()
                    .map(this::mapToProductResponse)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            // 외부 몰 장애가 다른 몰 검색에 영향을 주지 않도록 예외 격리
            // [Resilience] "The result is empty" 에러 등 API 오류 발생 시에도,
            // 만약 카테고리가 설정된 상태였다면 한 번 더 기회를 주는 것이 좋을 수 있음.
            if (intent.aliCategoryIds() != null && !intent.aliCategoryIds().isEmpty()) {
                try {
                    log.warn("🔄 [AliExpress Adapter] API 오류 발생 ({}) -> 카테고리 제거 후 재시도 (Last Attempt)", e.getMessage());
                    SearchIntent fallbackIntent = new SearchIntent(
                            intent.keywords(), intent.koreanKeyword(), intent.englishKeyword(),
                            intent.keywordPairs(), intent.sort(), intent.minPrice(), intent.maxPrice(),
                            intent.pageSize(), null);
                    AliSearchRawResponse retryRaw = aliExpressClient.fetchFromAliApi(fallbackIntent, userTrackingId);
                    if (retryRaw != null && retryRaw.getProducts() != null) {
                        return retryRaw.getProducts().stream().map(this::mapToProductResponse)
                                .collect(Collectors.toList());
                    }
                } catch (Exception retryEx) {
                    log.error("❌ [AliExpress Adapter] 재시도 실패: {}", retryEx.getMessage());
                }
            }

            log.error("❌ [AliExpress Adapter] 검색 프로세스 장애 | 의도: {} | 사유: {}", intent, e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 알리익스프레스 원시 응답 객체를 도메인 표준 ProductResponse로 매핑합니다.
     *
     * @param item 알리익스프레스 상품 원시 데이터
     * @return 서비스 표준 상품 응답 객체
     */
    private ProductResponse mapToProductResponse(AliSearchRawItem item) {
        List<String> images = item.getSmallImageUrls();
        if (images.isEmpty())
            images = List.of(item.getProductMainImageUrl());

        String categoryPath = String.format("%s > %s", item.getCategoryName1(), item.getCategoryName2());

        return AliExpressProductResponse.builder()
                .productId(String.valueOf(item.getProductId()))
                .title(item.getProductTitle())
                .originalPrice(parsePrice(item.getOriginalPrice()))
                .salePrice(parsePrice(item.getSalePrice()))
                .currency(item.getCurrency() != null ? item.getCurrency() : "KRW")
                .discountRate(item.getDiscount())
                .thumbnailUrl(item.getProductMainImageUrl())
                .imageUrls(images)
                .promotionUrl(item.getPromotionLink()) // Ali specific field
                .detailUrl(item.getProductDetailUrl())
                // .mallName(MALL_NAME)
                .mallName(MALL_NAME)
                .mallType(MallType.ALI_EXPRESS.name())
                .shopName(item.getShopName())
                .shopUrl(item.getShopUrl())
                .categoryPath(categoryPath)
                .rating(parseRating(item.getEvaluateRate()))
                .salesVolume(parseInteger(item.getLastestVolume()))
                .commissionRate(item.getCommissionRate())
                .build();
    }

    /**
     * 문자열 가격 정보를 Long 타입으로 안전하게 변환합니다.
     * 실패 시 0L을 반환합니다.
     */
    private Long parsePrice(String p) {
        try {
            return Double.valueOf(p).longValue();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 백분율 형식의 평점 문자열을 5.0 만점 기준으로 변환합니다.
     * 예: "80%" -> 4.0
     */
    private Double parseRating(String r) {
        try {
            double percent = Double.parseDouble(r.replace("%", ""));
            return Math.round((percent / RATING_FACTOR) * 10.0) / 10.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    /**
     * 판매량 문자열에서 숫자만 추출하여 파싱합니다.
     */
    private Integer parseInteger(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public MallType getMallType() {
        return MallType.ALI_EXPRESS;
    }
}
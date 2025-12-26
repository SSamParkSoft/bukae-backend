package com.java.bukae.product.adapter;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.*;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.infrastructure.aliexpress.AliExpressClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * <h2>AliExpress 글로벌 데이터 어댑터 (English-First Strategy)</h2>
 * <p>
 * 본 어댑터는 알리익스프레스 제휴 API와의 통신을 관리하며, 다음과 같은 전략을 수행합니다:
 * 1. 영문 검색 최적화: Gemini가 추출한 영문 키워드를 사용하여 글로벌 검색 재현율을 극대화합니다.
 * 2. 데이터 편평화: 깊은 JSON 구조를 서비스 표준 도메인 모델(ProductResponse, ProductDetailResponse)로 변환합니다.
 * 3. 비디오 소스 보장: 영상 제작에 필요한 이미지 리스트와 타이틀의 품질을 검증합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;

    // 서비스 표준 상수 정의
    private static final String DEFAULT_CURRENCY = "KRW";
    private static final String MALL_NAME = "AliExpress";
    private static final double RATING_NORMALIZATION_FACTOR = 20.0; // 100점 만점 -> 5.0점 만점

    /**
     * [검색] AI 분석 의도를 바탕으로 상품 리스트를 검색합니다.
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // 전략: Gemini가 생성한 리스트의 첫 번째(고품질 영문) 키워드를 검색어로 채택
        String searchKeyword = CollectionUtils.isEmpty(intent.keywords())
                ? "" : intent.keywords().get(0);

        if (!StringUtils.hasText(searchKeyword)) {
            log.warn("⚠️ [Ali Adapter] 유효한 검색 키워드가 없어 요청을 스킵합니다.");
            return Collections.emptyList();
        }

        log.info("🔎 [Ali Adapter] 검색 파이프라인 가동 | Keyword: [{}], MaxPrice: [{}]",
                searchKeyword, intent.maxPrice());

        int limit = (intent.pageSize() != null) ? intent.pageSize() : 20;

        try {
            // 1. 인프라 클라이언트를 통한 통신
            AliSearchRawResponse rawResponse = aliExpressClient.fetchFromAliApi(
                    searchKeyword,
                    intent.maxPrice(),
                    userTrackingId,
                    limit
            );

            List<AliSearchRawItem> rawItems = rawResponse.getProducts();

            if (CollectionUtils.isEmpty(rawItems)) {
                log.info("📦 [Ali Adapter] 검색 결과 없음 (Keyword: {})", searchKeyword);
                return Collections.emptyList();
            }

            // 2. 도메인 모델로 정규화 및 변환
            return rawItems.stream()
                    .map(this::mapToProductResponse)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("❌ [Ali Adapter] 검색 중 장애 발생: {}", e.getMessage());
            return Collections.emptyList(); // 검색 실패 시 빈 리스트 반환하여 전체 시스템 가용성 보장
        }
    }

    /**
     * [상세 조회] 상품 ID를 기반으로 영상 제작을 위한 풍부한 상세 데이터를 수집합니다.
     */
    @Override
    public ProductDetailResponse fetchDetail(String productId, String userTrackingId) {
        log.info("💎 [Ali Adapter] 상세 정보 수집 시작 | ID: [{}]", productId);

        // 1. 인프라 클라이언트 호출
        AliDetailRawResponse rawResponse = aliExpressClient.fetchProductDetail(productId, userTrackingId);

        // 2. 데이터 존재 여부 검증 (Fail-Fast)
        AliDetailRawItem item = rawResponse.getProducts().stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "해당 상품 정보를 찾을 수 없습니다."));

        // 3. 편평화 및 비디오 소스 가공 로직
        return mapToProductDetailResponse(item);
    }

    /**
     * 상세 정보 응답 객체(ProductDetailResponse)로 편평화 매핑
     */
    private ProductDetailResponse mapToProductDetailResponse(AliDetailRawItem item) {
        // 비디오 제작을 위한 이미지 리스트 보정 (상세 이미지가 없으면 메인 이미지로 대체)
        List<String> images = CollectionUtils.isEmpty(item.getProductSmallImageUrls())
                ? List.of(item.getProductMainImageUrl())
                : item.getProductSmallImageUrls();

        return new ProductDetailResponse(
                item.getProductId(),
                item.getProductTitle(),
                item.getProductMainImageUrl(),
                images,
                item.getProductDetailUrl(),
                parsePrice(item.getSalePrice()),
                parsePrice(item.getOriginalPrice()),
                DEFAULT_CURRENCY,
                item.getDiscount(),
                item.getShopName(),
                item.getShopUrl(),
                parseRating(item.getEvaluateRate()),
                parseInteger(item.getLastestVolume()),
                item.getFirstLevelCategoryName(),
                item.getPromotionLink(),
                item.getPromoCodeInfo() != null ? item.getPromoCodeInfo().getPromoCode() : null,
                item.getPromoCodeInfo() != null ? item.getPromoCodeInfo().getCodeValue() : null
        );
    }

    /**
     * 기본 검색 응답 객체(ProductResponse)로 정규화 매핑
     */
    private ProductResponse mapToProductResponse(AliSearchRawItem item) {
        return new ProductResponse(
                String.valueOf(item.getProductId()),
                item.getProductTitle(),
                parsePrice(item.getOriginalPrice()),
                parsePrice(item.getSalePrice()),
                DEFAULT_CURRENCY,
                item.getProductMainImageUrl(),
                item.getPromotionLink(),
                MALL_NAME,
                parseRating(item.getEvaluateRate())
        );
    }

    /**
     * [Helper] 문자열 가격("15.90")을 원화 단위 Long으로 안전하게 변환
     */
    private Long parsePrice(String priceStr) {
        try {
            if (!StringUtils.hasText(priceStr)) return 0L;
            return Double.valueOf(priceStr).longValue();
        } catch (Exception e) {
            log.warn("⚠️ 가격 파싱 실패: [{}]", priceStr);
            return 0L;
        }
    }

    /**
     * [Helper] "%" 평점 문자열을 5.0 만점 기준으로 변환
     */
    private Double parseRating(String rateStr) {
        try {
            if (!StringUtils.hasText(rateStr)) return 0.0;
            String cleanRate = rateStr.replace("%", "").trim();
            double percentage = Double.parseDouble(cleanRate);
            // 100점 기준을 5.0점 기준으로 스케일링 (예: 90% -> 4.5점)
            double scaled = percentage / RATING_NORMALIZATION_FACTOR;
            return Math.round(scaled * 10.0) / 10.0; // 소수점 첫째 자리까지 반올림
        } catch (Exception e) {
            return 0.0;
        }
    }

    /**
     * [Helper] 문자열 정수 값을 안전하게 Integer로 변환
     */
    private Integer parseInteger(String intStr) {
        try {
            if (!StringUtils.hasText(intStr)) return 0;
            return Integer.parseInt(intStr.replaceAll("[^0-9]", "")); // 숫자 외 문자 제거
        } catch (Exception e) {
            return 0;
        }
    }

    @Override public List<ProductResponse> fetchTrending() { return Collections.emptyList(); }
    @Override public MallType getMallType() { return MallType.ALI_EXPRESS; }
}
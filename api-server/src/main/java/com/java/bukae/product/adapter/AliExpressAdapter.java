package com.java.bukae.product.adapter;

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
 * <h2>AliExpress 쇼핑몰 어댑터</h2>
 *
 * <p>
 * AliExpress Affiliate API를 이용한 상품 검색 구현체입니다.
 * </p>
 *
 * <h3>책임 범위</h3>
 * <ul>
 *   <li>AI 검색 의도를 Ali API 요청 파라미터로 변환</li>
 *   <li>외부 API 호출</li>
 *   <li>Raw 응답 → 공통 ProductResponse 변환</li>
 *   <li>외부 장애 격리 (예외 전파 금지)</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    /** AliExpress 전용 API 클라이언트 */
    private final AliExpressClient aliExpressClient;

    /** 프론트 노출용 몰 이름 */
    private static final String MALL_NAME = "AliExpress";

    /** 평점(%) → 5점 만점 변환 계수 */
    private static final double RATING_FACTOR = 20.0;

    /**
     * AliExpress 상품 검색 수행
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {

        /*
         * 1️⃣ 검색 키워드 결정
         *
         * - 현재는 AI가 분석한 키워드 중 "대표 키워드 1개"만 사용
         * - 초기 단계에서 과도한 파라미터 조합을 피하기 위한
         *   의도적인 단순화 전략
         */
        String keyword = CollectionUtils.isEmpty(intent.keywords())
                ? ""
                : intent.keywords().get(0);

        if (!StringUtils.hasText(keyword)) {
            return Collections.emptyList();
        }

        /*
         * 2️⃣ 페이지 사이즈 결정 (기본값 20)
         */
        int limit = (intent.pageSize() != null)
                ? intent.pageSize()
                : 20;

        try {
            /*
             * 3️⃣ AliExpress 외부 API 호출
             */
            AliSearchRawResponse raw =
                    aliExpressClient.fetchFromAliApi(
                            keyword,
                            intent.maxPrice(),
                            userTrackingId,
                            limit
                    );

            /*
             * 4️⃣ Raw 데이터 → 공통 ProductResponse 변환
             */
            return raw.getProducts()
                    .stream()
                    .map(this::mapToProductResponse)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            /*
             * ❗ 중요:
             * Adapter 계층에서는 예외를 상위로 던지지 않는다.
             *
             * - 여러 쇼핑몰 동시 검색 시
             *   특정 몰 장애가 전체 검색 장애로 번지는 것을 방지
             */
            log.error("❌ [AliExpress Adapter] 검색 실패 | keyword={} | reason={}",
                    keyword, e.getMessage());

            return Collections.emptyList();
        }
    }

    /**
     * AliExpress Raw Item → 공통 ProductResponse 변환
     */
    private ProductResponse mapToProductResponse(AliSearchRawItem item) {

        /*
         * 이미지 리스트 처리
         * - 소형 이미지가 없을 경우 메인 이미지로 폴백
         */
        List<String> images = item.getSmallImageUrls();
        if (images.isEmpty()) {
            images = List.of(item.getProductMainImageUrl());
        }

        /*
         * 카테고리 경로 조합
         */
        String categoryPath = String.format(
                "%s > %s",
                item.getCategoryName1(),
                item.getCategoryName2()
        );

        return new ProductResponse(
                String.valueOf(item.getProductId()),
                item.getProductTitle(),
                parsePrice(item.getOriginalPrice()),
                parsePrice(item.getSalePrice()),
                item.getCurrency() != null ? item.getCurrency() : "KRW",
                item.getDiscount(),
                item.getProductMainImageUrl(),
                images,
                item.getPromotionLink(),
                item.getProductDetailUrl(),
                MALL_NAME,
                item.getShopName(),
                item.getShopUrl(),
                categoryPath,
                parseRating(item.getEvaluateRate()),
                parseInteger(item.getLastestVolume()),
                item.getCommissionRate()
        );
    }

    /**
     * 가격 문자열 → Long 변환
     */
    private Long parsePrice(String p) {
        try {
            return Double.valueOf(p).longValue();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 평점(%) → 5점 만점 Double 변환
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
     * 판매량 문자열 → Integer 변환
     */
    private Integer parseInteger(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 본 Adapter가 담당하는 쇼핑몰 타입
     */
    @Override
    public MallType getMallType() {
        return MallType.ALI_EXPRESS;
    }
}

package com.java.bukae.product.service;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * <h2>상품 검색 필터 (Product Search Filter)</h2>
 * <p>
 * 통합 검색 결과에 대한 필터링, 중복 제거, 개수 제한 등 후처리 로직을 담당합니다.
 * </p>
 */
@Slf4j
@Component
public class ProductSearchFilter {

    /**
     * 수집된 상품 목록에 대해 중복 제거, 셔플링, 최종 개수 제한을 수행합니다.
     *
     * @param products 원본 상품 목록
     * @param intent   메인 검색 의도 (페이지 사이즈 등 참고)
     * @return 필터링된 최종 상품 목록
     */
    public List<ProductResponse> filterAndLimit(List<ProductResponse> products, SearchIntent intent) {
        // 1. 중복 제거
        List<ProductResponse> uniqueProducts = products.stream()
                .filter(distinctByKey(ProductResponse::productId))
                .collect(Collectors.toList());

        // 2. UX를 위한 랜덤 셔플 (다양성 확보)
        Collections.shuffle(uniqueProducts);

        // 3. 개수 제한
        int limit = intent.pageSize() != null ? intent.pageSize() : 40;
        return uniqueProducts.stream()
                .limit(limit)
                .collect(Collectors.toList());
    }

    /**
     * 상품 가격이 사용자가 설정한 범위 내에 있는지 검증합니다.
     */
    public boolean isValidPriceRange(ProductResponse product, Integer minPrice, Integer maxPrice) {
        try {
            if (product.salePrice() == null)
                return true;

            long price = product.salePrice();

            // 최소 가격 검증 (엄격)
            if (minPrice != null && price < minPrice)
                return false;

            // 최대 가격 검증 (유연함: 20% 초과 허용)
            if (maxPrice != null && price > (maxPrice * 1.2))
                return false;

            return true;
        } catch (Exception e) {
            return true;
        }
    }

    private static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Map<Object, Boolean> seen = new ConcurrentHashMap<>();
        return t -> seen.putIfAbsent(keyExtractor.apply(t), Boolean.TRUE) == null;
    }
}

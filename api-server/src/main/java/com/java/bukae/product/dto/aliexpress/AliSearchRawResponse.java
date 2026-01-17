package com.java.bukae.product.dto.aliexpress;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.Collections;
import java.util.List;

/**
 * <h2>AliExpress Affiliate API 최상위 응답 DTO</h2>
 * <p>
 * 알리익스프레스의 5단계 중첩 JSON 구조를 매핑하며,
 * 비즈니스 로직에서 하위 계층에 쉽게 접근할 수 있는 편의 메서드를 제공합니다.
 * </p>
 */
@Getter
@Setter
public class AliSearchRawResponse {

    // 1단계: Root Wrapper
    @JsonProperty("aliexpress_affiliate_product_query_response")
    private QueryResponse queryResponse;

    @Getter
    @Setter
    public static class QueryResponse {
        // 2단계: Response Result Container
        @JsonProperty("resp_result")
        private RespResult respResult;
    }

    @Getter
    @Setter
    public static class RespResult {
        // 3단계: 실제 데이터와 상태 정보가 공존하는 계층
        @JsonProperty("result")
        private ResultData result;

        @JsonProperty("resp_code")
        private Integer respCode;

        @JsonProperty("resp_msg")
        private String respMsg;
    }

    @Getter
    @Setter
    public static class ResultData {
        // 4단계: 상품 리스트 래퍼
        @JsonProperty("products")
        private ProductWrapper products;
    }

    @Getter
    @Setter
    public static class ProductWrapper {
        // 5단계: 실제 상품 배열 (JSON 키: "product")
        @JsonProperty("product")
        private List<AliSearchRawItem> productList;
    }

    // ==========================================
    // ✨ 비즈니스 로직 편의를 위한 고도화 메서드
    // ==========================================

    /**
     * 알리 서버의 응답 코드를 반환합니다. (성공: 200 또는 0)
     */
    public Integer getRespCode() {
        if (queryResponse != null && queryResponse.getRespResult() != null) {
            return queryResponse.getRespResult().getRespCode();
        }
        return null;
    }

    /**
     * 알리 서버의 응답 메시지를 반환합니다. (에러 발생 시 사유 포함)
     */
    public String getRespMsg() {
        if (queryResponse != null && queryResponse.getRespResult() != null) {
            return queryResponse.getRespResult().getRespMsg();
        }
        return "Unknown Error (Response structure is empty)";
    }

    /**
     * 5단계 계층을 순회하여 실제 상품 리스트만 추출합니다. (NPE 방어)
     */
    public List<AliSearchRawItem> getProducts() {
        try {
            return queryResponse.getRespResult().getResult().getProducts().getProductList();
        } catch (NullPointerException e) {
            // 계층 구조 중 하나라도 null 이면 빈 리스트 반환
            return Collections.emptyList();
        }
    }
}
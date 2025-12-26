package com.java.bukae.product.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.Collections;
import java.util.List;

/**
 * [AliDetailRawResponse] - 알리 API의 중첩된 응답 구조 매핑
 */
@Getter @Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class AliDetailRawResponse {

    // ⭐️ 최상위 루트 노드는 AliExpressClient 에서 어느 지점부터 파싱하느냐에 따라 달라질 수 있음
    // 현재는 resp_result 부터 파싱하는 구조로 작성
    @JsonProperty("resp_result")
    private RespResult respResult;

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RespResult {
        @JsonProperty("resp_code") private Integer respCode;
        @JsonProperty("resp_msg") private String respMsg;
        @JsonProperty("result") private ResultDetail result;
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ResultDetail {
        // ⭐️ 중요: result -> products -> product (배열) 구조임
        @JsonProperty("products") private ProductListWrapper productsWrapper;
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ProductListWrapper {
        @JsonProperty("product") private List<AliDetailRawItem> productList;
    }

    /**
     * 비즈니스 로직(Adapter)에서 안전하게 데이터를 꺼내기 위한 Facade 메서드
     */
    public List<AliDetailRawItem> getProducts() {
        if (respResult == null || respResult.getResult() == null ||
                respResult.getResult().getProductsWrapper() == null) {
            return Collections.emptyList();
        }
        return respResult.getResult().getProductsWrapper().getProductList();
    }
}
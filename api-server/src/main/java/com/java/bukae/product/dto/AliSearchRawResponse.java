package com.java.bukae.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import java.util.Collections;
import java.util.List;

/**
 * [AliExpress Search API 전용] 최상위 응답 객체
 */
@Data
public class AliSearchRawResponse {
    @JsonProperty("resp_result")
    private AliSearchRespResult respResult;

    @Data
    public static class AliSearchRespResult {
        private AliSearchResult result;
        @JsonProperty("resp_code")
        private String respCode;
        @JsonProperty("resp_msg")
        private String respMsg;
    }

    @Data
    public static class AliSearchResult {
        @JsonProperty("total_record_count")
        private Integer totalRecordCount;
        private List<AliSearchRawItem> products; // 검색 전용 아이템 리스트
    }

    public List<AliSearchRawItem> getProducts() {
        if (respResult != null && respResult.getResult() != null) {
            return respResult.getResult().getProducts();
        }
        return Collections.emptyList();
    }
}
package com.java.bukae.product.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.Collections;
import java.util.List;

/**
 * [AliDetailRawResponse] - 알리 API의 실제 중첩 구조를 매핑
 */
@Getter @Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class AliDetailRawResponse {
    @JsonProperty("resp_result")
    private RespResult respResult;

    @Getter @Setter
    public static class RespResult {
        @JsonProperty("resp_code") private Integer respCode;
        @JsonProperty("resp_msg") private String respMsg;
        private ResultDetail result;
    }

    @Getter @Setter
    public static class ResultDetail {
        private List<AliDetailRawItem> products;
    }

    public List<AliDetailRawItem> getProducts() {
        return (respResult != null && respResult.getResult() != null)
                ? respResult.getResult().getProducts() : Collections.emptyList();
    }
}

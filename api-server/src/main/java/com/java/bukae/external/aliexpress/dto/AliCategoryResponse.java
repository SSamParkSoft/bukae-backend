package com.java.bukae.external.aliexpress.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.List;

@Getter
@ToString
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AliCategoryResponse {

    @JsonProperty("aliexpress_affiliate_category_get_response")
    private ResponseWrapper responseWrapper;

    // 편의 메서드: 비즈니스 로직에서 바로 결과를 꺼낼 수 있도록 함
    public RespResult getResp_result() {
        return responseWrapper != null ? responseWrapper.resp_result : null;
    }

    @Getter
    @ToString
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ResponseWrapper {
        @JsonProperty("resp_result")
        private RespResult resp_result;
    }

    @Getter
    @ToString
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RespResult {
        private Result result;
        private Integer resp_code;
        private String resp_msg;
    }

    @Getter
    @ToString
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Result {
        private Long total_result_count;
        private CategoryListWrapper categories;
    }

    @Getter
    @ToString
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CategoryListWrapper {
        private List<AliCategoryDto> category;
    }
}

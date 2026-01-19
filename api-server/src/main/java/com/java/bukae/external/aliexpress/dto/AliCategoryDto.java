package com.java.bukae.external.aliexpress.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

@Getter
@ToString
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AliCategoryDto {
    @com.fasterxml.jackson.annotation.JsonProperty("category_id")
    private Long categoryId;

    @com.fasterxml.jackson.annotation.JsonProperty("category_name")
    private String categoryName;

    @com.fasterxml.jackson.annotation.JsonProperty("parent_category_id")
    private Long parentCategoryId;
}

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
    private Long category_id;
    private String category_name;
    private Long parent_category_id;
}

package com.java.bukae.external.aliexpress.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@lombok.Setter
@Table(name = "ali_category")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AliCategory {

    @Id
    private Long categoryId;

    private String categoryName;

    private Long parentCategoryId;

    private Boolean isLeaf;

    @jakarta.persistence.Lob
    @jakarta.persistence.Column(columnDefinition = "TEXT")
    private String vectorJson;

    public AliCategory(Long categoryId, String categoryName, Long parentCategoryId, Boolean isLeaf) {
        this.categoryId = categoryId;
        this.categoryName = categoryName;
        this.parentCategoryId = parentCategoryId;
        this.isLeaf = isLeaf;
    }
}

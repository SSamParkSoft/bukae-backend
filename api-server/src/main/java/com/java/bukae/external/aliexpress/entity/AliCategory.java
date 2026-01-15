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

    private String categoryNameKo;

    private Long parentCategoryId;

    private Boolean isLeaf;

    @jakarta.persistence.Column(columnDefinition = "TEXT")
    private String descriptionKo; // 카테고리 설명 (의미적 범위)

    private String examplesKo; // 대표 예시 키워드

    @jakarta.persistence.Column(columnDefinition = "TEXT")
    private String vectorJson;

    // [Versioning] 임베딩 생성에 사용된 모델 ID (예: "gemini-embedding-001")
    // 모델이 변경되면 기존 벡터를 무효화하고 재생성하기 위함입니다.
    private String embeddingModelId;

    public AliCategory(Long categoryId, String categoryName, Long parentCategoryId, Boolean isLeaf) {
        this.categoryId = categoryId;
        this.categoryName = categoryName;
        this.parentCategoryId = parentCategoryId;
        this.isLeaf = isLeaf;
    }
}

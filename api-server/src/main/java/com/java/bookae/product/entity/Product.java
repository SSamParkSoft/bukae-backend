package com.java.bookae.product.entity;

import com.java.bookae.image.entity.Image;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 상품 정보를 담는 엔티티
 */
@Entity
@Table(name = "products")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Product {

    /**
     * 상품의 고유 식별자
     */
    @Id
    private UUID id;

    /**
     * 상품명
     */
    @Column(nullable = false)
    private String name;

    /**
     * 상품 설명
     */
    @Column(columnDefinition = "TEXT")
    private String description;

    /**
     * 상품이 등록된 쇼핑몰
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ShoppingMall shoppingMall;

    /**
     * 상품 별점
     */
    @Column
    private Double rating;

    /**
     * 상품 리뷰 수
     */
    @Column
    private Integer reviewCount;

    /**
     * 상품 가격
     */
    @Column
    private Long price;

    /**
     * 상품에 포함된 이미지 목록
     */
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Image> images = new ArrayList<>();

    /**
     * 생성 일시
     */
    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
* 마지막 수정 일시
     */
    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    //== 연관관계 편의 메소드 ==//
    /**
     * 상품에 이미지를 추가합니다. (양방향 관계 설정)
     * @param image 추가할 이미지
     */
    public void addImage(Image image) {
        images.add(image);
        image.setProduct(this);
    }

    /**
     * 상품에서 이미지를 제거합니다. (양방향 관계 설정)
     * @param image 제거할 이미지
     */
    public void removeImage(Image image) {
        images.remove(image);
        image.setProduct(null);
    }
}

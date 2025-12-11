package com.java.bukae.product.entity;

import com.github.f4b6a3.tsid.TsidCreator;
import com.java.bukae.image.entity.Image;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
        name = "products",
        indexes = {
                // [성능 최적화] ProductCode로 조회/중복체크가 빈번하므로 인덱스 필수
                @Index(name = "idx_product_code", columnList = "productCode")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class Product {

    @Id
    @Column(name = "id")
    private Long id;

    // [논리적 유니크 키]
    // DB의 Unique Constraint를 사용하여 데이터 무결성을 보장합니다.
    @Column(nullable = false, unique = true, length = 100)
    private String productCode;

    @Column(nullable = false)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ShoppingMall shoppingMall;

    @Column
    private Double rating;

    @Column
    private Integer reviewCount;

    @Column
    private Long price;

    // [애플리케이션 레벨의 정합성 관리 핵심]
    // 물리적 FK 제약조건이 없으므로(NO_CONSTRAINT), JPA가 삭제 수명주기를 전적으로 관리해야 합니다.
    // 1. cascade = CascadeType.ALL: Product 저장/삭제 시 Image도 함께 처리
    // 2. orphanRemoval = true: 리스트에서 Image를 제거하면, DB에서도 DELETE 쿼리를 날려 고아 데이터를 방지함
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Image> images = new ArrayList<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    // TSID 생성 (애플리케이션 레벨에서 ID 할당)
    @PrePersist
    public void generateId() {
        if (this.id == null) {
            this.id = TsidCreator.getTsid().toLong();
        }
    }

    // =================================================================
    // [연관관계 편의 메서드]
    // 객체 간의 정합성을 맞추기 위해 사용합니다.
    // =================================================================

    public void addImage(Image image) {
        this.images.add(image);
        image.setProduct(this);
    }

    public void removeImage(Image image) {
        this.images.remove(image);
        image.setProduct(null);
    }
}
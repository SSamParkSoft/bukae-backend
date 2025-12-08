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
@Table(name = "products")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Product {

    @Id
    @Column(name = "id")
    private Long id;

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

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Image> images = new ArrayList<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    public void generateId() {
        if (this.id == null) {
            this.id = TsidCreator.getTsid().toLong();
        }
    }

    /**
     * 상품에 이미지를 추가합니다.
     * @param image 추가할 이미지 엔티티
     */
    public void addImage(Image image) {
        this.images.add(image);
        image.setProduct(this);
    }

    /**
     * 상품에서 이미지를 제거합니다.
     * @param image 제거할 이미지 엔티티
     */
    public void removeImage(Image image) {
        this.images.remove(image);
        image.setProduct(null);
    }
}
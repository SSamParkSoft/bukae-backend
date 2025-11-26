package com.java.bukae.image.entity;

import com.fasterxml.jackson.annotation.JsonBackReference;
import com.java.bukae.product.entity.Product;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 이미지 정보를 담는 엔티티
 */
@Entity
@Table(name = "images")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Image {

    /**
     * 이미지의 고유 식별자
     */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /**
     * 이미지가 속한 상품
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    @JsonBackReference
    private Product product;

    /**
     * 이미지의 URL 주소
     */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String url;

    /**
     * 이미지 파일명
     */
    @Column
    private String filename;

    /**
     * Gemini API가 분석한 이미지 설명
     */
    @Column(columnDefinition = "TEXT")
    private String analysis;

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
}

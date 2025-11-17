package com.java.bookae.product.service;

import com.java.bookae.exception.ResourceNotFoundException;
import com.java.bookae.image.entity.Image;
import com.java.bookae.image.service.ImageService;
import com.java.bookae.product.dto.ProductRequest;
import com.java.bookae.product.entity.Product;
import com.java.bookae.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 상품 관련 비즈니스 로직을 처리하는 서비스
 */
@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final ImageService imageService;

    /**
     * 새로운 상품을 생성합니다.
     * @param request 상품 생성 요청 정보
     * @return 생성된 상품 엔티티
     */
    @Transactional
    public Product createProduct(ProductRequest request) {
        Product product = Product.builder()
                .name(request.getName())
                .description(request.getDescription())
                .shoppingMall(request.getShoppingMall())
                .rating(request.getRating())
                .reviewCount(request.getReviewCount())
                .price(request.getPrice())
                .build();

        if (request.getImageIds() != null && !request.getImageIds().isEmpty()) {
            request.getImageIds().forEach(imageId -> {
                Image image = imageService.getImageById(imageId);
                product.addImage(image);
            });
        }

        return productRepository.save(product);
    }

    /**
     * 모든 상품 목록을 조회합니다.
     * @return 상품 엔티티 목록
     */
    @Transactional(readOnly = true)
    public List<Product> getAllProducts() {
        return productRepository.findAll();
    }

    /**
     * ID로 특정 상품을 조회합니다.
     * @param id 조회할 상품의 ID
     * @return 조회된 상품 엔티티
     * @throws ResourceNotFoundException 해당 ID의 상품이 없을 경우
     */
    @Transactional(readOnly = true)
    public Product getProductById(UUID id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + id));
    }

    /**
     * 특정 상품의 정보를 수정합니다.
     * @param id 수정할 상품의 ID
     * @param request 수정할 상품 정보
     * @return 수정된 상품 엔티티
     */
    @Transactional
    public Product updateProduct(UUID id, ProductRequest request) {
        Product product = getProductById(id);
        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setShoppingMall(request.getShoppingMall());
        product.setRating(request.getRating());
        product.setReviewCount(request.getReviewCount());
        product.setPrice(request.getPrice());

        // 기존 이미지 목록을 초기화하고 새로운 이미지 목록으로 설정
        product.getImages().clear();
        if (request.getImageIds() != null && !request.getImageIds().isEmpty()) {
            request.getImageIds().forEach(imageId -> {
                Image image = imageService.getImageById(imageId);
                product.addImage(image);
            });
        }

        return productRepository.save(product);
    }

    /**
     * 특정 상품을 삭제합니다.
     * @param id 삭제할 상품의 ID
     */
    @Transactional
    public void deleteProduct(UUID id) {
        Product product = getProductById(id);
        productRepository.delete(product);
    }
}

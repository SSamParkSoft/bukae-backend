package com.java.bukae.product.service;

import com.java.bukae.exception.ResourceNotFoundException;
import com.java.bukae.image.entity.Image;
import com.java.bukae.image.event.ImageCreatedEvent;
import com.java.bukae.image.repository.ImageRepository;
import com.java.bukae.product.dto.InternalProductDto;
import com.java.bukae.product.dto.ProductRequest;
import com.java.bukae.product.entity.Product;
import com.java.bukae.product.entity.ShoppingMall;
import com.java.bukae.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 상품 관련 비즈니스 로직을 처리하는 서비스
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductService {

    private final ProductRepository productRepository;
    private final ImageRepository imageRepository;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 내부 로직에 따라 상품 데이터를 생성하고 DB에 저장합니다.
     */
    @Transactional
    public List<Product> generateAndSaveInternalProducts() {
        log.info("내부 로직을 통한 상품 생성 및 저장 시작");
        List<InternalProductDto> internalData = generateInternalProductData();
        List<Product> newProducts = new ArrayList<>();

        for (InternalProductDto data : internalData) {
            Product newProduct = Product.builder()
                    .name(data.getName())
                    .description(data.getDescription())
                    .shoppingMall(ShoppingMall.COUPANG)
                    .build();

            data.getImageUrls().forEach(url -> {
                Image newImage = new Image();
                newImage.setUrl(url);
                newProduct.addImage(newImage);
            });
            newProducts.add(newProduct);
        }

        List<Product> savedProducts = productRepository.saveAll(newProducts);

        for (Product product : savedProducts) {
            product.getImages().forEach(image ->
                    eventPublisher.publishEvent(new ImageCreatedEvent(image.getId(), product.getDescription()))
            );
        }

        log.info("총 {}개의 상품 저장 완료", savedProducts.size());
        return savedProducts;
    }

    private List<InternalProductDto> generateInternalProductData() {
        return List.of(
                new InternalProductDto("내부 생성 상품 A", "마사지기", List.of("https://dummy-url.com/1.png")),
                new InternalProductDto("내부 생성 상품 B", "마사지기", List.of("https://dummy-url.com/2.png"))
        );
    }

    /**
     * 페이징이 적용된 전체 상품 목록을 조회합니다.
     */
    @Transactional(readOnly = true)
    public Page<Product> getAllProducts(Pageable pageable) {
        return productRepository.findAll(pageable);
    }

    /**
     * ID로 특정 상품을 조회합니다. (이미지 포함 Fetch Join)
     */
    @Transactional(readOnly = true)
    public Product getProductById(Long id) {
        return productRepository.findByIdWithImages(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + id));
    }

    /**
     * 상품 정보를 수정합니다. ID는 DTO에 포함되어 있습니다.
     */
    @Transactional
    public Product updateProduct(ProductRequest request) {
        if (request.getId() == null) {
            throw new IllegalArgumentException("수정 시 상품 ID는 필수입니다.");
        }

        Product product = getProductById(request.getId());

        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setShoppingMall(request.getShoppingMall());
        product.setRating(request.getRating());
        product.setReviewCount(request.getReviewCount());
        product.setPrice(request.getPrice());

        product.getImages().clear();

        if (request.getImageIds() != null && !request.getImageIds().isEmpty()) {
            List<Image> images = imageRepository.findAllById(request.getImageIds());
            if (images.size() != request.getImageIds().size()) {
                log.warn("요청한 이미지 중 일부를 찾을 수 없습니다.");
            }
            images.forEach(product::addImage);
        }

        return product;
    }

    /**
     * 특정 상품을 삭제합니다.
     */
    @Transactional
    public void deleteProduct(Long id) {
        Product product = getProductById(id);
        productRepository.delete(product);
        log.info("상품 삭제 완료: ID={}", id);
    }
}
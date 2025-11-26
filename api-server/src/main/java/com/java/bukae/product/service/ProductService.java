package com.java.bukae.product.service;

import com.java.bukae.exception.ResourceNotFoundException;
import com.java.bukae.image.event.ImageCreatedEvent;
import com.java.bukae.image.service.ImageService;
import com.java.bukae.product.dto.InternalProductDto;
import com.java.bukae.product.dto.ProductRequest;
import com.java.bukae.product.entity.Product;
import com.java.bukae.product.entity.ShoppingMall;
import com.java.bukae.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.java.bukae.image.entity.Image;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 상품 관련 비즈니스 로직을 처리하는 서비스
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductService {

    private final ProductRepository productRepository;
    private final ImageService imageService;
    private final ApplicationEventPublisher eventPublisher; // ImageEnrichmentService 대신 주입

    /**
     * 내부 로직에 따라 상품 데이터를 생성하고 DB에 저장합니다.
     * @return 생성된 상품 엔티티 목록
     */
    @Transactional
    public List<Product> generateAndSaveInternalProducts() {
        log.info("내부 로직을 통한 상품 생성 및 저장 시작");
        List<InternalProductDto> internalData = generateInternalProductData();
        log.info("내부 데이터 생성 완료. 총 {}개의 상품 데이터가 생성되었습니다.", internalData.size());

        List<Product> savedProducts = new ArrayList<>();
        for (InternalProductDto data : internalData) {
            log.debug("상품 데이터 처리 시작: {}", data.getName());
            Product newProduct = Product.builder()
                    .id(UUID.randomUUID())
                    .name(data.getName())
                    .description(data.getDescription())
                    .shoppingMall(ShoppingMall.COUPANG)
                    .build();

            data.getImageUrls().forEach(url -> {
                Image newImage = new Image();
                newImage.setUrl(url);
                newProduct.addImage(newImage);
                log.debug("상품 '{}'에 이미지 추가: {}", newProduct.getName(), url);
            });
            Product savedProduct = productRepository.save(newProduct);
            savedProducts.add(savedProduct);
            log.info("상품 '{}'이(가) DB에 저장되었습니다. ID: {}", savedProduct.getName(), savedProduct.getId());

            // ✨ 이미지 생성을 이벤트로 발행
            savedProduct.getImages().forEach(image -> {
                log.debug("이미지 생성 이벤트 발행 (Image ID: {})", image.getId());
                eventPublisher.publishEvent(new ImageCreatedEvent(image.getId(), savedProduct.getDescription()));
            });
        }
        log.info("내부 로직을 통한 상품 생성 및 저장 완료");
        return savedProducts;
    }

    /**
     * (TODO) 상품 정보를 생성하는 내부 로직입니다.
     * 현재는 테스트용 가상 데이터를 반환합니다.
     * 여기에 실제 상품 생성 로직을 구현하시면 됩니다.
     */
    private List<InternalProductDto> generateInternalProductData() {
        log.info("내부 상품 데이터 생성 로직 실행 (더미 데이터 반환)");
        // TODO: 상품 정보 및 이미지 URL 생성 로직 구현
        return List.of(
                new InternalProductDto("내부 생성 상품 A", "마사지기", List.of("https://firebasestorage.googleapis.com/v0/b/bookae-ca660.firebasestorage.app/o/i1.png?alt=media&token=ad6b5761-c477-4825-8d7f-69f98815cf3d")),
                new InternalProductDto("내부 생성 상품 B", "마사지기", List.of("https://firebasestorage.googleapis.com/v0/b/bookae-ca660.firebasestorage.app/o/i2.png?alt=media&token=f7662bde-d9e2-4e86-8c44-7355a9b4459f"))
        );
    }

    /**
     * 모든 상품 목록을 조회합니다.
     * @return 상품 엔티티 목록
     */
    @Transactional(readOnly = true)
    public List<Product> getAllProducts() {
        log.info("모든 상품 조회");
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
        log.info("ID로 상품 조회: {}", id);
        return productRepository.findById(id)
                .orElseThrow(() -> {
                    log.warn("ID {}에 해당하는 상품을 찾을 수 없습니다.", id);
                    return new ResourceNotFoundException("Product not found with id: " + id);
                });
    }

    /**
     * 특정 상품의 정보를 수정합니다.
     * @param id 수정할 상품의 ID
     * @param request 수정할 상품 정보
     * @return 수정된 상품 엔티티
     */
    @Transactional
    public Product updateProduct(UUID id, ProductRequest request) {
        log.info("상품 수정 시작: ID={}, 요청 데이터={}", id, request);
        Product product = getProductById(id);
        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setShoppingMall(request.getShoppingMall());
        product.setRating(request.getRating());
        product.setReviewCount(request.getReviewCount());
        product.setPrice(request.getPrice());

        // 기존 이미지 목록을 초기화하고 새로운 이미지 목록으로 설정
        log.debug("상품 '{}'의 기존 이미지 목록 초기화", product.getName());
        product.getImages().clear();
        if (request.getImageIds() != null && !request.getImageIds().isEmpty()) {
            request.getImageIds().forEach(imageId -> {
                Image image = imageService.getImageById(imageId);
                product.addImage(image);
                log.debug("상품 '{}'에 이미지 추가 (ID: {})", product.getName(), imageId);
            });
        }

        Product updatedProduct = productRepository.save(product);
        log.info("상품 수정 완료: ID={}", updatedProduct.getId());
        return updatedProduct;
    }

    /**
     * 특정 상품을 삭제합니다.
     * @param id 삭제할 상품의 ID
     */
    @Transactional
    public void deleteProduct(UUID id) {
        log.info("상품 삭제 시작: ID={}", id);
        Product product = getProductById(id);
        productRepository.delete(product);
        log.info("상품 삭제 완료: ID={}", id);
    }
}

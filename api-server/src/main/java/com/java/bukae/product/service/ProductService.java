package com.java.bukae.product.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.java.bukae.exception.ResourceNotFoundException;
import com.java.bukae.image.entity.Image;
import com.java.bukae.image.event.ImageCreatedEvent;
import com.java.bukae.image.repository.ImageRepository;
import com.java.bukae.product.dto.CoupangImportRequest;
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
 * 상품 관련 비즈니스 로직을 처리하는 핵심 서비스
 * - 쿠팡 파트너스 API 연동 (검색, 골드박스, 랭킹)
 * - 쿠팡 상세 크롤링 및 임포트 (DB 저장 + AI 분석 트리거)
 * - 기본 CRUD (조회, 수정, 삭제)
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductService {

    private final ProductRepository productRepository;
    private final ImageRepository imageRepository;
    private final ApplicationEventPublisher eventPublisher;

    // [외부 서비스 주입]
    private final CoupangService coupangService;   // API 검색용
    private final CoupangScraper coupangScraper;   // 상세 크롤링용

    // =========================================================================
    // [1] 쿠팡 연동 로직 (검색 및 임포트)
    // =========================================================================

    /**
     * [핵심] 쿠팡 상품 임포트
     * 1. URL에서 고유 ID(ProductCode) 추출 및 중복 체크
     * 2. 상세 페이지 크롤링 (이미지 확보)
     * 3. DB 저장 (Product + Image)
     * 4. 이벤트 발행 (AI 분석 트리거)
     */
    @Transactional
    public Product importCoupangProduct(CoupangImportRequest request) {
        log.info("🚀 쿠팡 상품 임포트 시작: {}", request.getName());

        // 1. [추출] URL에서 쿠팡 상품 ID(ProductCode) 추출
        String productCode = extractCoupangProductId(request.getProductUrl());

        if (productCode == null) {
            log.warn("유효하지 않은 쿠팡 URL입니다: {}", request.getProductUrl());
            throw new IllegalArgumentException("유효하지 않은 쿠팡 상품 URL입니다.");
        }

        // 2. [중복 체크] 이미 등록된 ID인지 확인 (DB 조회 최소화)
        if (productRepository.existsByProductCode(productCode)) {
            log.warn("이미 등록된 상품입니다. Code: {}", productCode);
            throw new IllegalArgumentException("이미 등록된 상품입니다 (ID: " + productCode + ")");
        }

        // 3. 상세 이미지 크롤링 (Selenium)
        List<String> imageUrls = coupangScraper.scrapeDetailImages(request.getProductUrl());

        // 메인 썸네일도 포함 (리스트 맨 앞에 추가)
        if (request.getMainImageUrl() != null && !request.getMainImageUrl().isBlank()) {
            if (!imageUrls.contains(request.getMainImageUrl())) {
                imageUrls.add(0, request.getMainImageUrl());
            }
        }

        // 4. Product 엔티티 생성
        Product product = Product.builder()
                .productCode(productCode) // [중요] 고유 ID 저장
                .name(request.getName())
                .description(request.getProductUrl()) // 원본 URL은 참고용으로 저장
                .shoppingMall(ShoppingMall.COUPANG)
                .price(request.getPrice())
                .rating(0.0) // 초기값
                .reviewCount(0)
                .build();

        // 5. Image 엔티티 생성 및 연관관계 설정
        for (String url : imageUrls) {
            Image image = new Image();
            image.setUrl(url);
            // 파일명에 ProductCode를 넣어 식별 용이하게 함
            image.setFilename(productCode + "_" + imageUrls.indexOf(url));
            product.addImage(image);
        }

        // 6. DB 저장
        Product savedProduct = productRepository.save(product);
        log.info("상품 DB 저장 완료. ID: {}, Code: {}, 이미지 수: {}", savedProduct.getId(), productCode, imageUrls.size());

        // 7. [Event] 이미지 생성 이벤트 발행 -> ImageEnrichmentService (Gemini 분석)
        for (Image image : savedProduct.getImages()) {
            eventPublisher.publishEvent(new ImageCreatedEvent(image.getId(), savedProduct.getName()));
        }

        return savedProduct;
    }

    /**
     * 쿠팡 URL에서 상품 ID만 추출합니다.
     * 예: <a href="https://www.coupang.com/vp/products/7332029381?itemId=">...</a>... -> "7332029381"
     */
    private String extractCoupangProductId(String url) {
        try {
            if (url != null && url.contains("/products/")) {
                String[] parts = url.split("/products/");
                if (parts.length > 1) {
                    String idPart = parts[1];
                    int qMarkIdx = idPart.indexOf("?");
                    if (qMarkIdx != -1) {
                        return idPart.substring(0, qMarkIdx);
                    }
                    return idPart;
                }
            }
        } catch (Exception e) {
            log.error("쿠팡 ID 추출 중 오류: {}", url, e);
        }
        return null;
    }

    // --- 쿠팡 API 검색 메서드들 ---

    /**
     * 키워드 검색 (단순 조회)
     */
    @Transactional(readOnly = true)
    public List<InternalProductDto> searchCoupang(String keyword) {
        JsonNode jsonResult = coupangService.searchProducts(keyword, 20);
        return mapJsonToDto(jsonResult);
    }

    /**
     * 오늘의 골드박스(특가) 조회
     */
    @Transactional(readOnly = true)
    public List<InternalProductDto> getGoldBoxProducts() {
        JsonNode jsonResult = coupangService.getGoldBoxProducts();
        return mapJsonToDto(jsonResult);
    }

    /**
     * 카테고리별 베스트 상품 조회
     */
    @Transactional(readOnly = true)
    public List<InternalProductDto> getBestProducts(int categoryId) {
        JsonNode jsonResult = coupangService.getBestSellingProducts(categoryId, 20);
        return mapJsonToDto(jsonResult);
    }

    // JSON -> DTO 변환 헬퍼
    private List<InternalProductDto> mapJsonToDto(JsonNode jsonResult) {
        List<InternalProductDto> results = new ArrayList<>();
        if (jsonResult != null && jsonResult.isArray()) {
            for (JsonNode node : jsonResult) {
                results.add(InternalProductDto.builder()
                        .name(node.path("productName").asText())
                        .description(node.path("productUrl").asText()) // 목록 조회 시에는 URL을 설명 자리에 담아둠
                        .imageUrls(List.of(node.path("productImage").asText()))
                        .build());
            }
        }
        return results;
    }

    // =========================================================================
    // [2] 기본 CRUD 로직
    // =========================================================================

    /**
     * 전체 상품 목록 조회 (페이징)
     */
    @Transactional(readOnly = true)
    public Page<Product> getAllProducts(Pageable pageable) {
        return productRepository.findAll(pageable);
    }

    /**
     * 단건 조회 (예외 처리 포함)
     */
    @Transactional(readOnly = true)
    public Product getProductById(Long id) {
        return productRepository.findByIdWithImages(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + id));
    }

    /**
     * 상품 정보 수정
     * - 기본 정보 수정
     * - 이미지 리스트 교체 (기존 연결 해제 후 새 이미지 연결)
     */
    @Transactional
    public Product updateProduct(ProductRequest request) {
        if (request.getId() == null) {
            throw new IllegalArgumentException("수정 시 상품 ID는 필수입니다.");
        }

        Product product = getProductById(request.getId());

        // 기본 정보 업데이트 (Dirty Checking)
        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setShoppingMall(request.getShoppingMall());
        product.setRating(request.getRating());
        product.setReviewCount(request.getReviewCount());
        product.setPrice(request.getPrice());

        // 이미지 연관관계 수정
        // 기존 이미지를 모두 제거하고, 요청된 이미지 ID 목록으로 새로 채웁니다.
        if (request.getImageIds() != null) {
            product.getImages().clear(); // 기존 컬렉션 비우기

            if (!request.getImageIds().isEmpty()) {
                List<Image> images = imageRepository.findAllById(request.getImageIds());
                if (images.size() != request.getImageIds().size()) {
                    log.warn("요청한 이미지 ID 중 일부가 존재하지 않습니다.");
                }
                // 편의 메서드 addImage를 사용하여 연관관계 재설정
                images.forEach(product::addImage);
            }
        }

        return product;
    }

    /**
     * 상품 삭제
     */
    @Transactional
    public void deleteProduct(Long id) {
        Product product = getProductById(id);
        // CascadeType.ALL 설정에 의해 연관된 Image들도 함께 삭제되거나 고아 객체가 됨
        productRepository.delete(product);
        log.info("상품 삭제 완료: ID={}", id);
    }
}
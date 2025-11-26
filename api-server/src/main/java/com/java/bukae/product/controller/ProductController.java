package com.java.bukae.product.controller;

import com.java.bukae.image.dto.ImageResponse;
import com.java.bukae.product.dto.ProductRequest; // 누락된 임포트 추가
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.entity.Product;
import com.java.bukae.product.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid; // 누락된 임포트 추가
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j; // Slf4j 어노테이션 추가
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 상품 정보 관리를 위한 컨트롤러
 */
@Tag(name = "Product API", description = "상품 CRUD를 위한 API")
@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
@Slf4j // Slf4j 어노테이션 추가
public class ProductController {

    private final ProductService productService;

    /**
     * 내부 로직에 따라 상품을 생성하고 저장합니다.
     * @return 생성된 상품 정보 목록
     */
    @Operation(summary = "내부 로직으로 상품 일괄 생성", description = "내부 로직에 따라 여러 상품 정보를 생성하고 시스템에 등록합니다.")
    @PostMapping
    public ResponseEntity<List<ProductResponse>> generateAndSaveProducts() {
        log.info("상품 생성/저장 요청 시작");
        List<Product> createdProducts = productService.generateAndSaveInternalProducts();
        List<ProductResponse> response = createdProducts.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
        log.info("총 {}개의 상품이 성공적으로 생성 및 저장되었습니다.", response.size());
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    /**
     * 모든 상품 목록을 조회합니다.
     * @return 상품 정보 목록
     */
    @Operation(summary = "모든 상품 조회", description = "시스템에 등록된 모든 상품 목록을 조회합니다.")
    @GetMapping
    public ResponseEntity<List<ProductResponse>> getAllProducts() {
        log.info("모든 상품 조회 요청");
        List<Product> products = productService.getAllProducts();
        log.info("총 {}개의 상품이 조회되었습니다.", products.size());
        return ResponseEntity.ok(products.stream().map(this::toResponse).collect(Collectors.toList()));
    }

    /**
     * 특정 ID의 상품을 조회합니다.
     * @param id 조회할 상품의 ID
     * @return 상품 정보
     */
    @Operation(summary = "특정 상품 조회", description = "ID를 사용하여 특정 상품 정보를 조회합니다.")
    @GetMapping("/{id}")
    public ResponseEntity<ProductResponse> getProductById(@PathVariable UUID id) {
        log.info("ID로 상품 조회 요청: {}", id);
        Product product = productService.getProductById(id);
        log.info("상품 조회 완료: {}", id);
        return ResponseEntity.ok(toResponse(product));
    }

    /**
     * 특정 ID의 상품 정보를 수정합니다.
     * @param id 수정할 상품의 ID
     * @param request 수정할 상품 정보
     * @return 수정된 상품 정보
     */
    @Operation(summary = "상품 정보 수정", description = "ID를 사용하여 특정 상품 정보를 수정합니다.")
    @PutMapping("/{id}")
    public ResponseEntity<ProductResponse> updateProduct(@PathVariable UUID id, @Valid @RequestBody ProductRequest request) {
        log.info("상품 수정 요청 시작: ID={}, 요청 데이터={}", id, request);
        Product updatedProduct = productService.updateProduct(id, request);
        log.info("상품 수정 완료: ID={}", id);
        return ResponseEntity.ok(toResponse(updatedProduct));
    }

    /**
     * 특정 ID의 상품을 삭제합니다.
     * @param id 삭제할 상품의 ID
     * @return 응답 없음
     */
    @Operation(summary = "상품 삭제", description = "ID를 사용하여 특정 상품 정보를 삭제합니다.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteProduct(@PathVariable UUID id) {
        log.info("상품 삭제 요청 시작: ID={}", id);
        productService.deleteProduct(id);
        log.info("상품 삭제 완료: ID={}", id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Product 엔티티를 ProductResponse DTO로 변환합니다.
     * @param product 변환할 Product 엔티티
     * @return 변환된 ProductResponse DTO
     */
    private ProductResponse toResponse(Product product) {
        return ProductResponse.builder()
                .id(product.getId())
                .name(product.getName())
                .description(product.getDescription())
                .shoppingMall(product.getShoppingMall())
                .rating(product.getRating())
                .reviewCount(product.getReviewCount())
                .price(product.getPrice())
                .images(product.getImages().stream()
                        .map(image -> new ImageResponse(image.getId(), image.getUrl()))
                        .collect(Collectors.toList()))
                .build();
    }
}

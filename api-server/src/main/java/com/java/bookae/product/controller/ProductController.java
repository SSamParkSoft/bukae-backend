package com.java.bookae.product.controller;

import com.java.bookae.image.dto.ImageResponse;
import com.java.bookae.product.dto.ProductRequest;
import com.java.bookae.product.dto.ProductResponse;
import com.java.bookae.product.entity.Product;
import com.java.bookae.product.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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
public class ProductController {

    private final ProductService productService;

    /**
     * 새로운 상품을 생성합니다.
     * @param request 상품 생성 요청 정보
     * @return 생성된 상품 정보
     */
    @Operation(summary = "상품 생성", description = "새로운 상품 정보를 시스템에 등록합니다.")
    @PostMapping
    public ResponseEntity<ProductResponse> createProduct(@Valid @RequestBody ProductRequest request) {
        Product createdProduct = productService.createProduct(request);
        return new ResponseEntity<>(toResponse(createdProduct), HttpStatus.CREATED);
    }

    /**
     * 모든 상품 목록을 조회합니다.
     * @return 상품 정보 목록
     */
    @Operation(summary = "모든 상품 조회", description = "시스템에 등록된 모든 상품 목록을 조회합니다.")
    @GetMapping
    public ResponseEntity<List<ProductResponse>> getAllProducts() {
        List<Product> products = productService.getAllProducts();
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
        Product product = productService.getProductById(id);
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
        Product updatedProduct = productService.updateProduct(id, request);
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
        productService.deleteProduct(id);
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

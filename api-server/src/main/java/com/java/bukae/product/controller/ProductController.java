package com.java.bukae.product.controller;

import com.java.bukae.product.dto.ProductDeleteRequest;
import com.java.bukae.product.dto.ProductRequest;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@Tag(name = "상품 API", description = "상품 CRUD 및 관리를 위한 API")
@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
@Slf4j
public class ProductController {

    private final ProductService productService;

    @Operation(summary = "내부 로직으로 상품 일괄 생성")
    @PostMapping("/init") // 경로가 겹칠 수 있어 명시적 경로 추가 권장
    public ResponseEntity<List<ProductResponse>> generateAndSaveProducts() {
        log.info("상품 생성/저장 요청 시작");
        List<ProductResponse> response = productService.generateAndSaveInternalProducts().stream()
                .map(ProductResponse::from)
                .collect(Collectors.toList());
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    /**
     * 페이징이 적용된 상품 조회
     * 예시: /api/v1/products?page=0&size=20&sort=createdAt,desc
     */
    @Operation(summary = "모든 상품 조회 (페이징)", description = "상품 목록을 페이지 단위로 조회합니다. (기본 20개, 최신순)")
    @GetMapping
    public ResponseEntity<Page<ProductResponse>> getAllProducts(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {

        log.info("상품 목록 조회 요청: 페이지={}, 사이즈={}", pageable.getPageNumber(), pageable.getPageSize());
        Page<ProductResponse> response = productService.getAllProducts(pageable)
                .map(ProductResponse::from);

        return ResponseEntity.ok(response);
    }

    /**
     * Body에 포함된 ID로 상품 수정
     * URL: PUT /api/v1/products
     */
    @Operation(summary = "상품 정보 수정", description = "DTO에 포함된 ID를 사용하여 상품 정보를 수정합니다.")
    @PutMapping
    public ResponseEntity<ProductResponse> updateProduct(@Valid @RequestBody ProductRequest request) {
        log.info("상품 수정 요청: ID={}", request.getId());
        ProductResponse response = ProductResponse.from(productService.updateProduct(request));
        return ResponseEntity.ok(response);
    }

    /**
     * Body에 포함된 ID로 상품 삭제
     * URL: DELETE /api/v1/products
     * 주의: 일부 프록시나 클라이언트는 DELETE 메서드에 Body를 담는 것을 제한할 수 있습니다.
     */
    @Operation(summary = "상품 삭제", description = "DTO에 포함된 ID를 사용하여 상품을 삭제합니다.")
    @DeleteMapping
    public ResponseEntity<Void> deleteProduct(@Valid @RequestBody ProductDeleteRequest request) {
        log.info("상품 삭제 요청: ID={}", request.getId());
        productService.deleteProduct(request.getId());
        return ResponseEntity.noContent().build();
    }

    // 단건 조회는 여전히 PathVariable이 자연스럽지만, 원한다면 이것도 Query Param으로 바꿀 수 있습니다.
    // 하지만 리소스 식별 원칙상 GET은 Path나 Query Param을 유지하는 게 좋습니다.
    @Operation(summary = "특정 상품 조회")
    @GetMapping("/{id}")
    public ResponseEntity<ProductResponse> getProductById(@PathVariable Long id) {
        return ResponseEntity.ok(ProductResponse.from(productService.getProductById(id)));
    }
}
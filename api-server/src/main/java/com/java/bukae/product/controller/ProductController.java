package com.java.bukae.product.controller;

import com.java.bukae.product.dto.*;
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

@Tag(name = "상품 API", description = "상품 CRUD 및 쿠팡 연동(검색/임포트) API")
@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
@Slf4j
public class ProductController {

    private final ProductService productService;

    // ================= [기본 CRUD] =================

    @Operation(summary = "모든 상품 조회 (페이징)", description = "상품 목록을 페이지 단위로 조회합니다. (기본 20개, 최신순)")
    @GetMapping
    public ResponseEntity<Page<ProductResponse>> getAllProducts(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(productService.getAllProducts(pageable).map(ProductResponse::from));
    }

    @Operation(summary = "특정 상품 조회")
    @GetMapping("/{id}")
    public ResponseEntity<ProductResponse> getProductById(@PathVariable Long id) {
        return ResponseEntity.ok(ProductResponse.from(productService.getProductById(id)));
    }

    @Operation(summary = "상품 정보 수정")
    @PutMapping
    public ResponseEntity<ProductResponse> updateProduct(@Valid @RequestBody ProductRequest request) {
        return ResponseEntity.ok(ProductResponse.from(productService.updateProduct(request)));
    }

    @Operation(summary = "상품 삭제")
    @DeleteMapping
    public ResponseEntity<Void> deleteProduct(@Valid @RequestBody ProductDeleteRequest request) {
        productService.deleteProduct(request.getId());
        return ResponseEntity.noContent().build();
    }

    // ================= [쿠팡 API 연동] =================

    @Operation(summary = "[관리자] 쿠팡 키워드 검색", description = "쿠팡 파트너스 API로 상품을 검색합니다. (DB 저장 X)")
    @GetMapping("/search/coupang")
    public ResponseEntity<List<InternalProductDto>> searchCoupang(@RequestParam String keyword) {
        return ResponseEntity.ok(productService.searchCoupang(keyword));
    }

    @Operation(summary = "[관리자] 골드박스(특가) 조회", description = "오늘의 특가 상품 목록을 가져옵니다.")
    @GetMapping("/search/coupang/goldbox")
    public ResponseEntity<List<InternalProductDto>> getGoldBox() {
        return ResponseEntity.ok(productService.getGoldBoxProducts());
    }

    @Operation(summary = "[관리자] 카테고리 베스트 조회", description = "카테고리 ID 기반 인기 상품을 가져옵니다. (예: 가전=101500)")
    @GetMapping("/search/coupang/best/{categoryId}")
    public ResponseEntity<List<InternalProductDto>> getBestProducts(@PathVariable int categoryId) {
        return ResponseEntity.ok(productService.getBestProducts(categoryId));
    }

    // ================= [쿠팡 임포트 (핵심)] =================

    @Operation(summary = "[관리자] 쿠팡 상품 가져오기 (Import)", description = "선택한 쿠팡 상품을 DB에 저장하고, 상세 이미지를 크롤링하여 AI 분석을 시작합니다.")
    @PostMapping("/import/coupang")
    public ResponseEntity<ProductResponse> importCoupang(@Valid @RequestBody CoupangImportRequest request) {
        log.info("쿠팡 상품 임포트 요청: {}", request.getName());
        var product = productService.importCoupangProduct(request);
        return ResponseEntity.ok(ProductResponse.from(product));
    }
}
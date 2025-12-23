package com.java.bukae.product.controller;

import com.java.bukae.product.application.ProductSearchFacade;
import com.java.bukae.product.controller.docs.ProductSearchControllerDocs;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.ProductSearchResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequiredArgsConstructor
public class ProductSearchController implements ProductSearchControllerDocs {

    private final ProductSearchFacade productSearchFacade;

    @Override
    public ResponseEntity<ProductSearchResponse> search(ProductSearchRequest request) {
        log.info("📥 [API] 상품 검색 요청 접수: Query=[{}]", request.query());

        // 비즈니스 로직 수행 및 Correlation ID 생성
        String correlationId = productSearchFacade.initiateSearch(request);

        // Map 대신 전용 DTO 객체 반환 ✨
        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(ProductSearchResponse.of(correlationId));
    }
}
package com.java.bukae.product.controller;

import com.java.bukae.product.application.ProductSearchFacade;
import com.java.bukae.product.dto.ProductSearchRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * <h2>상품 검색 컨트롤러</h2>
 * 자연어 기반의 비동기 검색 요청을 수신합니다.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
public class ProductSearchController {

    private final ProductSearchFacade productSearchFacade;

    /**
     * [비동기] 상품 검색 요청 접수
     * @return 202 Accepted 상태와 함께 작업 추적을 위한 correlationId 반환
     */
    @PostMapping("/search")
    public ResponseEntity<Map<String, String>> search(
            @RequestBody ProductSearchRequest request) {

        log.info("📥 [API] 상품 검색 요청 수신: Query=[{}], Mall=[{}]",
                request.query(), request.targetMall());

        // 비즈니스 로직 및 MQ 발행 위임
        String correlationId = productSearchFacade.initiateSearch(request);

        //작업이 접수되었음을 알리는 202 Accepted 반환
        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(Map.of("correlationId", correlationId));
    }
}
package com.java.bukae.product.controller;

import com.java.bukae.product.application.ProductSearchFacade;
import com.java.bukae.product.controller.docs.ProductSearchControllerDocs;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.security.principal.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <h2>상품 검색 컨트롤러 (Product Search Controller)</h2>
 * <p>
 * 클라이언트(Frontend/Client App)로부터의 상품 검색 요청을 진입점(Entry Point)입니다.<br>
 * 사용자 인증 정보를 바탕으로 개인화된 검색을 Facade 계층에 위임합니다.
 * </p>
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/products")
public class ProductSearchController implements ProductSearchControllerDocs {

    private final ProductSearchFacade productSearchFacade;

    @Override
    @PostMapping("/search")
    public ResponseEntity<List<ProductResponse>> search(
            @RequestBody ProductSearchRequest request,
            @AuthenticationPrincipal UserPrincipal userPrincipal) {

        log.info("📥 [API] 상품 검색 요청 수신 | 사용자 UUID: [{}], 쿼리: [{}]",
                userPrincipal.getId(), request.query());

        List<ProductResponse> results = productSearchFacade.search(request, userPrincipal.getId());

        return ResponseEntity.ok(results);
    }
}
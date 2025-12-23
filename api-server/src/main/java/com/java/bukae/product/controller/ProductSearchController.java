package com.java.bukae.product.controller;

import com.java.bukae.product.application.ProductSearchFacade;
import com.java.bukae.product.controller.docs.ProductSearchControllerDocs;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.ProductSearchResponse;
import com.java.bukae.security.principal.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequiredArgsConstructor
public class ProductSearchController implements ProductSearchControllerDocs {

    private final ProductSearchFacade productSearchFacade;

    @Override
    public ResponseEntity<ProductSearchResponse> search(
            ProductSearchRequest request,
            @AuthenticationPrincipal UserPrincipal userPrincipal) {

        log.info("📥 [API] 상품 검색 요청 수신 | User ID: [{}], Query: [{}]",
                userPrincipal.getId() , request.query());

        String correlationId = productSearchFacade.initiateSearch(request);

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(ProductSearchResponse.of(correlationId));
    }
}
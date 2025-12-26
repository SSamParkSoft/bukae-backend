package com.java.bukae.product.controller;

import com.java.bukae.product.application.ProductDetailFacade;
import com.java.bukae.product.controller.docs.ProductDetailControllerDocs;
import com.java.bukae.product.dto.ProductDetailRequest;
import com.java.bukae.product.dto.ProductSearchResponse;
import com.java.bukae.security.principal.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * <h2>ProductDetailController</h2>
 * 상품 상세 수집 프로세스의 진입점입니다.
 * 비동기 처리를 위해 Facade에 작업을 위임하고 즉시 작업 ID를 반환합니다.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/products/detail")
public class ProductDetailController implements ProductDetailControllerDocs {

    private final ProductDetailFacade productDetailFacade;

    @Override
    public ResponseEntity<ProductSearchResponse> getDetail(
            ProductDetailRequest request,
            UserPrincipal userPrincipal) {

        log.info("📥 [API] 상품 상세 정보 수집 요청 수신 | User: [{}], Mall: [{}], ProductID: [{}]",
                userPrincipal.getId(),
                request.targetMall(),
                request.productId());

        String correlationId = productDetailFacade.initiateDetailFetch(request);

        log.info("✅ [API] 작업 수락 완료 | CorrelationId: [{}]", correlationId);

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(ProductSearchResponse.of(correlationId));
    }
}
package com.java.bukae.coupang.controller;

import com.java.bukae.coupang.controller.docs.CoupangControllerDocs;
import com.java.bukae.coupang.dto.CoupangProductDto;
import com.java.bukae.coupang.dto.DeepLinkRequest;
import com.java.bukae.coupang.dto.DeepLinkResponse;
import com.java.bukae.coupang.service.CoupangService;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/v1/coupang")
@RequiredArgsConstructor
public class CoupangController implements CoupangControllerDocs {

    private final CoupangService coupangService;

    @Override
    @PostMapping("/deeplink")
    public ResponseEntity<DeepLinkResponse> generateDeepLink(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody DeepLinkRequest request
    ) {
        String userId = principal.getId().toString();

        log.info("🔗 [API] 딥링크 변환 요청 - User: {}, URL: {}", userId, request.getOriginalUrl());

        return ResponseEntity.ok(coupangService.generateDeepLink(request, userId));
    }

    @Override
    @GetMapping("/search")
    public ResponseEntity<List<CoupangProductDto>> search(@RequestParam String keyword) {
        log.info("🔎 [API] 쿠팡 상품 검색 요청 - Keyword: {}", keyword);
        return ResponseEntity.ok(coupangService.searchProducts(keyword, 20));
    }

    @Override
    @GetMapping("/goldbox")
    public ResponseEntity<List<CoupangProductDto>> getGoldBox() {
        log.info("📦 [API] 쿠팡 골드박스(특가) 조회 요청");
        return ResponseEntity.ok(coupangService.getGoldBoxProducts());
    }

    @Override
    @GetMapping("/best/{categoryId}")
    public ResponseEntity<List<CoupangProductDto>> getBest(@PathVariable int categoryId) {
        log.info("🏆 [API] 쿠팡 카테고리 베스트 조회 요청 - CategoryID: {}", categoryId);
        return ResponseEntity.ok(coupangService.getBestProducts(categoryId, 20));
    }
}
package com.java.bukae.external.aliexpress.controller;

import com.java.bukae.external.aliexpress.controller.docs.AdminCategoryControllerDocs;
import com.java.bukae.external.aliexpress.service.AliCategoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/categories")
public class AdminCategoryController implements AdminCategoryControllerDocs {

    private final AliCategoryService aliCategoryService;

    @Override
    @PostMapping("/generate-descriptions")
    public ResponseEntity<String> generateDescriptions() {
        log.info("👮‍♂️ [Admin] 카테고리 데이터 강화 배치(Translation+Metadata+Vector)를 요청받았습니다.");

        aliCategoryService.startBatchEnrichment();

        return ResponseEntity.ok("데이터 강화 배치가 백그라운드에서 시작되었습니다. (번역->설명->임베딩 순차 진행)");
    }
}

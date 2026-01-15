package com.java.bukae.external.aliexpress.controller;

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
public class AdminCategoryController {

    private final AliCategoryService aliCategoryService;

    /**
     * [Admin] 카테고리 데이터 종합 강화 (Batch)
     * <p>
     * 1. 한국어 번역 (없으면 생성)
     * 2. 의미론적 메타데이터(설명/예시) 생성 (없으면 생성)
     * 3. 임베딩(Vector) 생성 (없거나 변경시 생성)
     * </p>
     */
    @PostMapping("/generate-descriptions")
    public ResponseEntity<String> generateDescriptions() {
        log.info("👮‍♂️ [Admin] 카테고리 데이터 강화 배치(Translation+Metadata+Vector)를 요청받았습니다.");

        // 장시간 실행되는 작업이므로 별도 스레드에서 실행
        new Thread(aliCategoryService::startBatchEnrichment).start();

        return ResponseEntity.ok("데이터 강화 배치가 백그라운드에서 시작되었습니다. (번역->설명->임베딩 순차 진행)");
    }
}

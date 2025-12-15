package com.java.bukae.studio.service;

import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.studio.dto.ScriptRequest;
import com.java.bukae.studio.dto.ScriptResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScriptService {

    private final GeminiClient geminiClient;

    public List<ScriptResponse> generateScript(UUID userId, ScriptRequest request) {
        log.info("[Script] 대본 생성 시작 - User: {}, Topic: {}, ImgCount: {}",
                userId, request.getTopic(), request.getImageUrls().size());

        // 1. 이미지 분석 (병렬 처리)
        List<String> analyzedDescriptions = analyzeImagesParallel(request.getImageUrls(), request.getDescription());

        // 2. 최종 대본 생성
        List<String> scriptSegments = geminiClient.generateScript(
                request.getDescription(),
                analyzedDescriptions,
                request.getType()
        );

        // 3. 결과 매핑
        List<ScriptResponse> responses = new ArrayList<>();
        int size = Math.min(request.getImageUrls().size(), scriptSegments.size());

        for (int i = 0; i < size; i++) {
            responses.add(new ScriptResponse(
                    request.getImageUrls().get(i),
                    scriptSegments.get(i)
            ));
        }

        return responses;
    }

    private List<String> analyzeImagesParallel(List<String> imageUrls, String context) {
        List<CompletableFuture<String>> futures = imageUrls.stream()
                .map(url -> CompletableFuture.supplyAsync(() -> {
                    try {
                        return geminiClient.analyzeImage(url, context);
                    } catch (Exception e) {
                        log.error("[Script] 이미지 분석 실패: URL={}", url, e);
                        return "이미지 분석 실패";
                    }
                }))
                .toList();

        return futures.stream()
                .map(CompletableFuture::join)
                .toList();
    }
}
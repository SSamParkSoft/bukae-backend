package com.java.bukae.studio.service;

import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.studio.dto.ScriptRequest;
import com.java.bukae.studio.dto.ScriptResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Slf4j
@Service
public class ScriptService {

    private final GeminiClient geminiClient;
    private final Executor apiExecutor;

    // @Qualifier 명시를 위해 생성자 직접 작성 (Lombok @RequiredArgsConstructor와 충돌 방지)
    public ScriptService(GeminiClient geminiClient, @Qualifier("apiExecutor") Executor apiExecutor) {
        this.geminiClient = geminiClient;
        this.apiExecutor = apiExecutor;
    }

    public List<ScriptResponse> generateScript(UUID userId, ScriptRequest request) {
        log.info("[Script] 대본 생성 시작 - User: {}, Topic: {}, ImgCount: {}",
                userId, request.getTopic(), request.getImageUrls().size());

        // 1. 이미지 분석 (병렬 처리 - 전용 스레드 풀 사용)
        List<String> analyzedDescriptions = analyzeImagesParallel(request.getImageUrls(), request.getDescription());

        // 2. 최종 대본 생성 (Gemini 호출)
        List<String> scriptSegments = geminiClient.generateScript(
                request.getDescription(),
                analyzedDescriptions,
                request.getType()
        );

        // 3. 결과 매핑 (이미지 URL과 대본 짝지기)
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

    /**
     * Scatter-Gather 패턴: 여러 이미지를 병렬로 분석 후 결과 취합
     */
    private List<String> analyzeImagesParallel(List<String> imageUrls, String context) {
        List<CompletableFuture<String>> futures = imageUrls.stream()
                .map(url -> CompletableFuture.supplyAsync(() -> {
                    // 비동기 작업 내부 (apiExecutor 스레드에서 실행됨)
                    try {
                        return geminiClient.analyzeImage(url, context);
                    } catch (Exception e) {
                        // 개별 이미지 분석 실패가 전체 프로세스를 죽이지 않도록 처리
                        log.error("[Script] 이미지 분석 실패: URL={}", url, e);
                        return "(이미지 분석 불가 - 시스템 오류)";
                    }
                }, apiExecutor)) // [핵심] 여기서 전용 Executor 사용!
                .toList();

        // 모든 비동기 작업이 끝날 때까지 대기 후 결과 수집 (Blocking)
        return futures.stream()
                .map(CompletableFuture::join)
                .toList();
    }
}
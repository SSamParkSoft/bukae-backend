package com.java.bukae.studio.service;

import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.studio.dto.ScriptRequest;
import com.java.bukae.studio.dto.ScriptResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StopWatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 대본 생성 도메인 서비스.
 * <p>
 * 사용자 입력과 이미지를 기반으로 AI 모델(Gemini)을 호출하여 쇼츠/릴스용 대본을 생성합니다.
 * 외부 API 호출의 지연 시간을 최소화하기 위해 병렬 처리 패턴이 적용되어 있습니다.
 * </p>
 */
@Slf4j
@Service
public class ScriptService {

    private static final String ANALYSIS_FALLBACK_TEXT = "(이미지 분석 불가 - 시스템 오류)";

    private final GeminiClient geminiClient;
    private final Executor apiExecutor;

    /**
     * @param geminiClient Gemini API 연동 클라이언트
     * @param apiExecutor  비동기 작업을 위한 전용 스레드 풀 (General Pool 오염 방지)
     */
    public ScriptService(GeminiClient geminiClient, @Qualifier("apiExecutor") Executor apiExecutor) {
        this.geminiClient = geminiClient;
        this.apiExecutor = apiExecutor;
    }

    /**
     * 이미지 분석 및 대본 생성 메인 프로세스.
     *
     * @param userId  요청 사용자 ID (로깅 및 트래킹 용도)
     * @param request 대본 생성 요청 DTO (이미지 URL 리스트, 설명, 톤앤매너 등 포함)
     * @return 이미지와 매핑된 대본 세그먼트 리스트
     */
    public List<ScriptResponse> generateScript(UUID userId, ScriptRequest request) {
        // 성능 모니터링을 위한 StopWatch
        StopWatch stopWatch = new StopWatch("ScriptGeneration");

        log.info("[Script-Start] User: {}, Topic: {}, ImgCount: {}",
                userId, request.getTopic(), request.getImageUrls().size());

        try {
            // -------------------------------------------------------
            // Step 1. 이미지 병렬 분석 (Scatter)
            // -------------------------------------------------------
            stopWatch.start("ImageAnalysis");

            // 이미지 설명이 없으면 분석 단계를 건너뛰거나, 빈 리스트 처리 등 비즈니스 로직에 따라 분기 가능
            List<String> imageUrls = request.getImageUrls();
            if (imageUrls == null || imageUrls.isEmpty()) {
                log.warn("[Script-Warn] 이미지가 없는 요청입니다. User: {}", userId);
                return Collections.emptyList();
            }

            List<String> analyzedDescriptions = analyzeImagesParallel(imageUrls, request.getDescription());
            stopWatch.stop();

            // -------------------------------------------------------
            // Step 2. 최종 대본 생성 (Gemini API 호출)
            // -------------------------------------------------------
            stopWatch.start("ScriptGeneration");

            List<String> scriptSegments = geminiClient.generateScript(
                    request.getDescription(),
                    analyzedDescriptions,
                    request.getType()
            );
            stopWatch.stop();

            // -------------------------------------------------------
            // Step 3. 결과 매핑 및 응답 구성 (Gather & Map)
            // -------------------------------------------------------
            List<ScriptResponse> responses = mapScriptsToImages(imageUrls, scriptSegments);

            log.info("[Script-End] 생성 완료. TotalTime: {}ms, User: {}",
                    stopWatch.getTotalTimeMillis(), userId);

            return responses;

        } catch (Exception e) {
            log.error("[Script-Error] 대본 생성 중 치명적 오류 발생. User: {}", userId, e);
            throw e; // Controller 레벨의 GlobalExceptionHandler 에서 처리하도록 전파
        }
    }

    /**
     * Scatter-Gather Pattern 구현부.
     * 여러 이미지를 별도의 스레드에서 동시에 분석하여 전체 응답 시간을 단축합니다.
     *
     * @param imageUrls 분석할 이미지 URL 리스트
     * @param context   이미지 분석 시 참고할 문맥(Context)
     * @return 순서가 보장된 분석 결과 리스트
     */
    private List<String> analyzeImagesParallel(List<String> imageUrls, String context) {
        List<CompletableFuture<String>> futures = imageUrls.stream()
                .map(url -> CompletableFuture.supplyAsync(() -> {
                    // [Async Execution] IO 바운드 작업이므로 전용 Executor 사용
                    try {
                        return geminiClient.analyzeImage(url, context);
                    } catch (Exception e) {
                        // [Fail-Safe Strategy]
                        // 개별 이미지 분석 실패가 전체 트랜잭션을 롤백시키지 않도록 Fallback 처리
                        log.warn("[Script-ImageAnalysis] 분석 실패 (Soft Fail). URL: {} - Cause: {}", url, e.getMessage());
                        return ANALYSIS_FALLBACK_TEXT;
                    }
                }, apiExecutor))
                .toList();

        // [Blocking] 모든 비동기 작업이 완료될 때까지 대기 (join)
        // Stream의 순서는 유지되므로 입력된 이미지 순서와 결과 리스트의 순서가 일치함이 보장됨.
        return futures.stream()
                .map(CompletableFuture::join)
                .toList();
    }

    /**
     * 이미지 URL 리스트와 생성된 대본 세그먼트를 1:1 매핑합니다.
     * <p>
     * Note: AI 모델 특성상 요청한 개수와 응답 개수가 일치하지 않을 수 있으므로,
     * 더 적은 쪽을 기준으로 리스트를 생성하여 IndexOutOfBoundsException을 방지합니다.
     * </p>
     */
    private List<ScriptResponse> mapScriptsToImages(List<String> imageUrls, List<String> scriptSegments) {
        List<ScriptResponse> responses = new ArrayList<>();
        int imageSize = imageUrls.size();
        int scriptSize = scriptSegments.size();
        int mappingSize = Math.min(imageSize, scriptSize);

        if (imageSize != scriptSize) {
            log.warn("[Script-Mismatch] 이미지 수({})와 대본 세그먼트 수({})가 일치하지 않습니다. 최소값 기준으로 매핑합니다.",
                    imageSize, scriptSize);
        }

        for (int i = 0; i < mappingSize; i++) {
            responses.add(new ScriptResponse(
                    imageUrls.get(i),
                    scriptSegments.get(i)
            ));
        }
        return responses;
    }
}
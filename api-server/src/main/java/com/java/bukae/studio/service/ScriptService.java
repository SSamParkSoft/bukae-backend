package com.java.bukae.studio.service;

import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.external.gemini.service.GeminiContentClient;
import com.java.bukae.studio.dto.request.AutoCreateScriptRequest;
import com.java.bukae.studio.dto.request.UserEditGuideRequest;
import com.java.bukae.studio.dto.request.UserEditScriptRequest;
import com.java.bukae.studio.dto.response.AutoCreateScriptResponse;
import com.java.bukae.studio.dto.response.UserEditGuideResponse;
import com.java.bukae.studio.dto.response.UserEditScriptResponse;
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
 * [대본 생성 서비스]
 * <p>
 * 사용자 입력과 이미지를 기반으로 AI 모델(Gemini)을 호출하여 쇼츠/릴스용 대본을 생성합니다.
 * 외부 API 호출의 지연 시간을 최소화하기 위해 병렬 처리 패턴이 적용되어 있습니다.
 * </p>
 */
@Slf4j
@Service
public class ScriptService {

    private static final String ANALYSIS_FALLBACK_TEXT = "(이미지 분석 불가 - 시스템 오류)";

    private final GeminiContentClient geminiContentClient;
    private final Executor apiExecutor;

    /**
     * @param geminiContentClient Gemini API 연동 클라이언트
     * @param apiExecutor         비동기 작업을 위한 전용 스레드 풀 (General Pool 오염 방지)
     */
    public ScriptService(GeminiContentClient geminiContentClient, @Qualifier("apiExecutor") Executor apiExecutor) {
        this.geminiContentClient = geminiContentClient;
        this.apiExecutor = apiExecutor;
    }

    /**
     * 이미지 분석 및 대본 생성 메인 프로세스.
     *
     * @param userId  요청 사용자 ID (로깅 및 트래킹 용도)
     * @param request 대본 생성 요청 DTO (이미지 URL 리스트, 설명, 톤앤매너 등 포함)
     * @return 이미지와 매핑된 대본 세그먼트 리스트
     */
    public List<AutoCreateScriptResponse> generateAutoCreateScript(UUID userId, AutoCreateScriptRequest request) {
        // 성능 모니터링을 위한 StopWatch
        StopWatch stopWatch = new StopWatch("ScriptGeneration");

        log.info("[Script-Start] User: {}, Topic: {}, ImgCount: {}",
                userId, request.getProduct().title(), request.getImageUrls().size());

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

            List<String> analyzedDescriptions = analyzeImagesParallel(imageUrls, request.getProduct().title());
            stopWatch.stop();

            // -------------------------------------------------------
            // Step 2. 최종 대본 생성 (Gemini API 호출)
            // -------------------------------------------------------
            stopWatch.start("ScriptGeneration");

            List<String> scriptSegments = geminiContentClient.generateScript(
                    request.getProduct(),
                    analyzedDescriptions,
                    request.getType());
            stopWatch.stop();

            // -------------------------------------------------------
            // Step 3. 결과 매핑 및 응답 구성 (Gather & Map)
            // -------------------------------------------------------
            List<AutoCreateScriptResponse> responses = mapScriptsToImages(imageUrls, scriptSegments);

            log.info("[Script-End] 생성 완료. TotalTime: {}ms, User: {}",
                    stopWatch.getTotalTimeMillis(), userId);

            return responses;

        } catch (Exception e) {
            log.error("[Script-Error] 대본 생성 중 치명적 오류 발생. User: {}", userId, e);
            throw e; // Controller 레벨의 GlobalExceptionHandler 에서 처리하도록 전파
        }
    }

    /*
     * [고도화된 이미지 병렬 분석]
     * 각 이미지의 개별 특징을 추출하되, 순서 정보를 부여하여 나중에 스토리를 엮을 수 있게 합니다.
     */
    private List<String> analyzeImagesParallel(List<String> imageUrls, String productInfo) {
        int totalCount = imageUrls.size();

        List<CompletableFuture<String>> futures = new ArrayList<>();
        for (int i = 0; i < totalCount; i++) {
            final int seq = i + 1; // 1번 장면, 2번 장면...
            final String url = imageUrls.get(i);

            futures.add(CompletableFuture.supplyAsync(() -> {
                try {
                    // 단순 상품 정보가 아니라 "몇 번째 장면인지" 힌트를 주어 분석력을 높임
                    String promptContext = String.format("[%d/%d 장면] 상품명: %s", seq, totalCount, productInfo);
                    return geminiContentClient.analyzeImage(url, promptContext);
                } catch (Exception e) {
                    log.warn("⚠️ [장면 {} 분석 실패] URL: {}", seq, url);
                    return ANALYSIS_FALLBACK_TEXT;
                }
            }, apiExecutor));
        }

        return futures.stream()
                .map(CompletableFuture::join)
                .toList();
    }

    /**
     * [User Video Workflow - Step 1]
     * 사용자 촬영 비디오용(Filming) 대본 생성
     */
    public List<UserEditScriptResponse> generateUserEditScriptOnly(UUID userId, UserEditScriptRequest request) {
        log.info("[Script-UserEdit-ScriptOnly] Start User: {}", userId);

        List<GeminiResponse.ScriptOnlySegment> segments = geminiContentClient.generateUserEditScriptOnly(
                request.getProduct(),
                request.getType());

        // 2. Response 매핑
        return segments.stream()
                .map(s -> UserEditScriptResponse.builder()
                        .scene(s.getScene())
                        .script(s.getScript())
                        .duration(s.getDuration())
                        .build())
                .toList();
    }

    /**
     * [User Video Workflow - Step 2]
     * 사용자 촬영 비디오용(Filming) 촬영 가이드 생성
     */
    public List<UserEditGuideResponse> generateUserEditGuide(UUID userId, UserEditGuideRequest request) {
        log.info("[Script-UserEdit-Guide] Start User: {}", userId);

        List<GeminiResponse.ScriptSegment> segments = geminiContentClient.generateUserEditGuide(
                request.getProduct(),
                request.getType(),
                request.getPreviousScripts());

        // 2. Response 매핑
        return segments.stream()
                .map(s -> UserEditGuideResponse.builder()
                        .scene(s.getScene())
                        .script(s.getScript())
                        .actionGuide(s.getActionGuide())
                        .duration(s.getDuration())
                        .build())
                .toList();
    }

    /**
     * 이미지 URL 리스트와 생성된 대본 세그먼트를 1:1 매핑합니다.
     * <p>
     * Note: AI 모델 특성상 요청한 개수와 응답 개수가 일치하지 않을 수 있으므로,
     * 더 적은 쪽을 기준으로 리스트를 생성하여 IndexOutOfBoundsException을 방지합니다.
     * </p>
     */
    private List<AutoCreateScriptResponse> mapScriptsToImages(List<String> imageUrls, List<String> scriptSegments) {
        List<AutoCreateScriptResponse> responses = new ArrayList<>();
        int imageSize = imageUrls.size();
        int scriptSize = scriptSegments.size();
        int mappingSize = Math.min(imageSize, scriptSize);

        if (imageSize != scriptSize) {
            log.warn("[Script-Mismatch] 이미지 수({})와 대본 세그먼트 수({})가 일치하지 않습니다. 최소값 기준으로 매핑합니다.",
                    imageSize, scriptSize);
        }

        for (int i = 0; i < mappingSize; i++) {
            responses.add(AutoCreateScriptResponse.builder()
                    .imageUrl(imageUrls.get(i))
                    .script(scriptSegments.get(i))
                    .build());
        }
        return responses;
    }
}

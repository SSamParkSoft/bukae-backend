package com.java.bukae.studio.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.gemini.service.GeminiContentClient;
import com.java.bukae.studio.dto.request.StudioMetaRequest;
import com.java.bukae.studio.dto.response.CreateDescriptionResponse;
import com.java.bukae.studio.dto.response.CreateHashtagsResponse;
import com.java.bukae.studio.dto.response.CreateTitleResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.SocketTimeoutException;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * [스튜디오 메타 서비스]
 * <p>
 * AI 모델(Gemini)을 연동하여 제목, 설명, 해시태그 등 각 목적에 맞는 메타데이터를 생성 및 가공합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudioMetaService {

    private final GeminiContentClient geminiContentClient;

    /**
     * AI 기반 영상 제목 생성
     */
    public CreateTitleResponse createVideoTitle(UUID userId, StudioMetaRequest request) {
        String result = executeAiTask(userId, "제목",
                () -> geminiContentClient.generateVideoTitle(request.productDescription(), request.script()));

        return new CreateTitleResponse(result);
    }

    /**
     * AI 기반 영상 상세 설명 생성
     */
    public CreateDescriptionResponse createVideoDescription(UUID userId, StudioMetaRequest request) {
        String result = executeAiTask(userId, "상세설명",
                () -> geminiContentClient.generateVideoDescription(request.productDescription(), request.script()));

        return new CreateDescriptionResponse(result);
    }

    /**
     * AI 기반 해시태그 생성 (문자열 파싱 포함)
     */
    public CreateHashtagsResponse createVideoHashtags(UUID userId, StudioMetaRequest request) {
        String rawTags = executeAiTask(userId, "해시태그",
                () -> geminiContentClient.generateVideoHashtags(request.productDescription(), request.script()));

        // DTO 내부의 정적 팩토리 메서드를 통해 List로 변환
        return CreateHashtagsResponse.fromRawString(rawTags);
    }

    /**
     * [AI 호출 공통 템플릿]
     * 반복되는 로깅, 성능 측정, 예외 처리를 한 곳에서 관리합니다.
     * 
     * @param userId     사용자 식별자
     * @param taskName   작업 이름 (로그용)
     * @param aiSupplier AI 호출 함수
     * @return 생성된 텍스트 결과
     */
    private String executeAiTask(UUID userId, String taskName, Supplier<String> aiSupplier) {
        log.info("🚀 [StudioMeta] AI {} 작업 시작 - User: {}", taskName, userId);
        long startTime = System.currentTimeMillis();

        try {
            String result = aiSupplier.get();

            if (result == null || result.isBlank()) {
                log.warn("⚠️ [StudioMeta] AI {} 결과가 비어 있음 - User: {}", taskName, userId);
                throw new BusinessException(ErrorCode.AI_RESPONSE_EMPTY);
            }

            log.info("✅ [StudioMeta] AI {} 완료 - User: {}, 소요시간: {}ms",
                    taskName, userId, (System.currentTimeMillis() - startTime));
            return result;

        } catch (Exception e) {
            handleException(userId, taskName, e, startTime);
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED); // HandleException에서 throw함
        }
    }

    private void handleException(UUID userId, String taskName, Exception e, long startTime) {
        long duration = System.currentTimeMillis() - startTime;
        log.error("❌ [StudioMeta] AI {} 실패 - User: {}, 소요시간: {}ms, Error: {}",
                taskName, userId, duration, e.getMessage());

        if (e instanceof BusinessException)
            throw (BusinessException) e;

        // 타임아웃이나 네트워크 오류 처리
        if (e.getCause() instanceof SocketTimeoutException || e.getMessage().toLowerCase().contains("timeout")) {
            throw new BusinessException(ErrorCode.AI_TIMEOUT);
        }

        throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
    }
}

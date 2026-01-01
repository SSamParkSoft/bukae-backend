package com.java.bukae.studio.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.gemini.service.GeminiClient;
import com.java.bukae.studio.dto.CreateTitleResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.SocketTimeoutException;
import java.util.UUID;

/**
 * [영상 제목 생성 서비스]
 * <p>
 * 스튜디오 도메인의 영상 콘텐츠 제목 생성을 담당하는 서비스 클래스입니다.
 * (StudioMetaService와 역할이 중복될 수 있으므로 추후 통합 고려 대상입니다.)
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TitleService {

    private final GeminiClient geminiClient;

    /**
     * AI 기반 영상 제목 생성 수행
     * * [설계 의도]
     * 1. 외부 API 호출(Network I/O)이 포함되므로 DB 커넥션 점유를 방지하기 위해 @Transactional을 선언하지 않음.
     * 2. 외부 서비스 지연에 따른 스레드 차단 방지를 위해 내부적으로 타임아웃 처리가 전제되어야 함.
     *
     * @param userId             요청 사용자 식별자
     * @param productDescription 상품에 대한 핵심 설명
     * @param script             분석할 영상 대본 텍스트
     * @return CreateTitleResponse 생성된 AI 제목 결과
     * @throws BusinessException AI 서비스 응답 지연, 생성 실패, 혹은 부적절한 콘텐츠일 경우 발생
     */
    public CreateTitleResponse createVideoTitle(UUID userId, String productDescription, String script) {
        log.info("🎬 [AI 제목 생성] 프로세스 시작 - 사용자ID: {}", userId);

        long startTime = System.currentTimeMillis();

        try {
            // 1. Gemini API 호출 (외부 연동)
            // 외부 라이브러리/클라이언트 내부에서 발생할 수 있는 Timeout 및 Runtime Exception에 대비
            String generatedTitle = geminiClient.generateVideoTitle(productDescription, script);

            // 2. 응답 데이터 무결성 검증
            // AI 모델이 빈 문자열을 반환하거나 가용량을 초과하여 정상 응답을 주지 못한 경우 처리
            if (generatedTitle == null || generatedTitle.isBlank()) {
                log.warn("⚠️ [AI 제목 생성] 결과값이 비어 있음 - 사용자ID: {}", userId);
                throw new BusinessException(ErrorCode.AI_RESPONSE_EMPTY);
            }

            long duration = System.currentTimeMillis() - startTime;
            log.info("✅ [AI 제목 생성] 완료 - 사용자ID: {}, 소요시간: {}ms, 생성제목: {}",
                    userId, duration, generatedTitle);

            return new CreateTitleResponse(generatedTitle);

        } catch (BusinessException e) {
            // 내부 로직에서 던져진 BusinessException은 그대로 전파
            throw e;
        } catch (Exception e) {
            // 3. 예외 상황별 세부 에러 매핑 (Exception Mapping)
            long duration = System.currentTimeMillis() - startTime;
            log.error("❌ [AI 제목 생성] 실패 - 사용자ID: {}, 소요시간: {}ms, 에러메시지: {}",
                    userId, duration, e.getMessage());

            // 타임아웃 관련 예외 여부 확인 (SocketTimeoutException 등이 원인일 경우)
            if (e.getCause() instanceof SocketTimeoutException || e.getMessage().contains("timeout")) {
                throw new BusinessException(ErrorCode.AI_TIMEOUT);
            }

            // 그 외 모든 외부 연동 오류는 AI 생성 실패로 정의
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        }
    }
}
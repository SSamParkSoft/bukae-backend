package com.java.bukae.image.service;

import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.image.entity.Image;
import com.java.bukae.image.event.ImageCreatedEvent;
import com.java.bukae.image.repository.ImageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * 이미지 분석 및 설명을 처리하는 서비스
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImageEnrichmentService {

    private final ImageRepository imageRepository;
    private final GeminiClient geminiClient;

    /**
     * 트랜잭션 커밋 후 ImageCreatedEvent를 비동기적으로 처리하는 리스너
     * @param event 이미지 생성 이벤트
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleImageCreatedEvent(ImageCreatedEvent event) {
        log.info("이미지 생성 이벤트 수신 (커밋 후): {}", event.getImageId());
        enrichImage(event.getImageId(), event.getProductDescription());
    }

    /**
     * 특정 이미지를 분석하고 그 결과를 저장합니다. (동기 처리)
     * @param imageId 분석할 이미지의 ID
     * @param productDescription 이미지와 관련된 상품 설명
     */
    @Transactional
    public void enrichImage(UUID imageId, String productDescription) {
        log.info("이미지 분석 시작: {}", imageId);
        try {
            Image image = imageRepository.findById(imageId)
                    .orElseThrow(() -> new IllegalArgumentException("Image not found with id: " + imageId));

            // GeminiClient를 통해 이미지 분석 요청
            String analysisResult = geminiClient.analyzeImage(image.getUrl(), productDescription);

            // 분석 결과를 이미지 엔티티에 저장
            image.setAnalysis(analysisResult);
            imageRepository.save(image);
            log.info("이미지 분석 및 저장 완료: {} -> {}", imageId, analysisResult);

        } catch (Exception e) {
            log.error("이미지 분석 중 오류 발생 (ID: {}): {}", imageId, e.getMessage(), e);
            // TODO: 오류 발생 시 처리 로직 (예: 재시도, 상태 업데이트, 알림 등)
        }
    }
}

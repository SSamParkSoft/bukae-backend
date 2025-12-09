package com.java.bukae.image.service;

import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.image.dto.ScriptRequest;
import com.java.bukae.image.dto.ScriptResponse;
import com.java.bukae.image.entity.Image;
import com.java.bukae.image.event.ImageCreatedEvent;
import com.java.bukae.image.repository.ImageRepository;
import com.java.bukae.product.entity.Product;
import com.java.bukae.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 이미지 분석 및 설명을 처리하는 서비스
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImageEnrichmentService {

    private final ProductRepository productRepository;
    private final ImageRepository imageRepository;
    private final GeminiClient geminiClient;

    /**
     * 트랜잭션 커밋 후 ImageCreatedEvent를 비동기적으로 처리하는 리스너
     */
    @Async("myThreadPool")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleImageCreatedEvent(ImageCreatedEvent event) {
        try {
            // Record는 getPrefix 없이 필드명 그대로 메서드 호출
            log.info("이미지 생성 이벤트 수신 (커밋 후): ID={}", event.imageId());

            // event.getProductDescription() -> event.productDescription()
            enrichImage(event.imageId(), event.productDescription());

        } catch (Exception e) {
            log.error("이미지 후처리 실패 - ID: {}, 사유: {}", event.imageId(), e.getMessage());
        }
    }

    /**
     * 특정 이미지를 분석하고 그 결과를 저장합니다. (동기 처리)
     */
    @Transactional
    public void enrichImage(Long imageId, String productDescription) {
        log.info("이미지 분석 시작: ID={}", imageId);
        try {
            Image image = imageRepository.findById(imageId)
                    .orElseThrow(() -> new IllegalArgumentException("Image not found with id: " + imageId));

            // GeminiClient를 통해 이미지 분석 요청
            String analysisResult = geminiClient.analyzeImage(image.getUrl(), productDescription);

            // 분석 결과를 이미지 엔티티에 저장 (Dirty Checking)
            image.setAnalysis(analysisResult);

            log.info("이미지 분석 및 저장 완료: ID={}", imageId);

        } catch (Exception e) {
            log.error("이미지 분석 중 오류 발생 (ID: {}): {}", imageId, e.getMessage(), e);
        }
    }

    /**
     * 선택한 이미지들에 맞춰 쇼츠 대본을 생성합니다.
     */
    @Transactional(readOnly = true)
    public List<ScriptResponse> generateScripts(ScriptRequest request) {
        Product product = productRepository.findById(request.getProductId())
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + request.getProductId()));

        List<Long> imageIds = request.getImageIds();

        List<Image> images = imageRepository.findAllById(imageIds);

        Map<Long, Image> imageMap = images.stream()
                .collect(Collectors.toMap(Image::getId, Function.identity()));

        List<String> analyses = new ArrayList<>();

        for (Long id : imageIds) {
            Image img = imageMap.get(id);
            if (img == null) {
                throw new IllegalArgumentException("이미지 없음: " + id);
            }

            String analysis = (img.getAnalysis() != null && !img.getAnalysis().isEmpty())
                    ? img.getAnalysis()
                    : "이미지 설명 없음 (분석 전)";
            analyses.add(analysis);
        }

        List<String> scriptSegments = geminiClient.generateScript(
                product.getDescription(),
                analyses,
                request.getType()
        );

        List<ScriptResponse> scriptResponses = new ArrayList<>();
        int size = Math.min(imageIds.size(), scriptSegments.size());

        for (int i = 0; i < size; i++) {
            Long imgId = imageIds.get(i);
            String scriptPart = scriptSegments.get(i);
            scriptResponses.add(new ScriptResponse(imgId, scriptPart));
        }

        return scriptResponses;
    }
}
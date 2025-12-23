package com.java.bukae.product.consumer;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.dto.SearchTaskMessage;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.List;

/**
 * <h2>상품 검색 비동기 메시지 컨슈머</h2>
 * <p>
 * RabbitMQ 로부터 수신된 검색 요청을 처리하고, Gemini AI 분석 및
 * 쇼핑몰 어댑터 실행 결과를 WebSocket(STOMP)으로 클라이언트에 푸시합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProductSearchConsumer {

    private final GeminiClient geminiClient;
    private final ShoppingAdapterRegistry adapterRegistry;
    private final SimpMessagingTemplate messagingTemplate;

    /**
     * RabbitMQ 상품 검색 큐 리스너
     * @param message 큐에서 수신된 검색 작업 명세 (correlationId, query, targetMall, userTrackingId 포함)
     */
    @RabbitListener(queues = "${rabbitmq.product.search.queue.name}")
    public void processSearch(SearchTaskMessage message) {
        final long startTime = System.currentTimeMillis();
        final String correlationId = message.correlationId();
        final String userTrackingId = message.userTrackingId();
        final MallType mallType = message.targetMall();

        log.info("🚀 [Async Pipeline] 작업 수락 | ID: [{}] | Mall: [{}] | UserID: [{}]",
                correlationId, mallType, userTrackingId);

        try {
            // STEP 1: [AI Analysis] Gemini 를 활용한 자연어 의도 파악 (pageSize 포함)
            SearchIntent intentFromAI = analyzeIntentWithFallback(message.query());

            // STEP 2: [Intent Merge] AI 결과와 메시지 큐의 메타데이터 병합
            // ⭐️ SearchIntent 레코드의 5개 파라미터를 모두 충족하도록 수정
            SearchIntent finalIntent = new SearchIntent(
                    intentFromAI.keywords(),
                    mallType.name(),         // Enum 을 String 으로 변환하여 저장
                    intentFromAI.category(),
                    intentFromAI.maxPrice(),
                    intentFromAI.pageSize()  // Gemini 가 판단한 페이지 크기 반영
            );

            log.info("🧠 [AI Result] 의도 분석 완료 | Keywords: {} | Category: {} | PageSize: {}",
                    finalIntent.keywords(), finalIntent.category(), finalIntent.pageSize());

            // STEP 3: [Adapter Execution] 전략 패턴 기반의 쇼핑몰 검색 수행
            // ⭐️ MallType Enum 을 직접 전달하여 어댑터 조회
            log.info("🛒 [Adapter Call] 검색 어댑터 호출 시작 | Mall: [{}]", mallType);
            List<ProductResponse> results = adapterRegistry.getAdapter(mallType)
                    .search(finalIntent, userTrackingId);

            // STEP 4: [Real-time Delivery] STOMP 프로토콜을 이용한 실시간 결과 푸시
            sendResultsToUser(correlationId, results);

            long duration = System.currentTimeMillis() - startTime;
            log.info("✅ [Pipeline Success] 전체 처리 완료 | ID: [{}] | Results: {}건 | Latency: {}ms",
                    correlationId, results.size(), duration);

        } catch (BusinessException e) {
            log.warn("⚠️ [Business Warn] 처리 중단 | ID: [{}] | Reason: {}", correlationId, e.getMessage());
            sendErrorMessage(correlationId, e.getMessage());
        } catch (Exception e) {
            log.error("❌ [System Error] 치명적 장애 발생 | ID: [{}] | Message: {}", correlationId, e.getMessage(), e);
            sendErrorMessage(correlationId, "서버 통신 중 장애가 발생했습니다. 잠시 후 다시 시도해주세요.");
        }
    }

    /**
     * AI 분석 장애 혹은 키워드 미추출 시 시스템 가용성을 보장하기 위한 폴백 로직
     */
    private SearchIntent analyzeIntentWithFallback(String query) {
        try {
            SearchIntent intent = geminiClient.analyzeShoppingQuery(query);

            if (CollectionUtils.isEmpty(intent.keywords())) {
                log.warn("⚠️ [Fallback] AI 키워드 추출 실패 -> 원문 쿼리 직접 사용");
                // ⭐️ 5개 파라미터 규격 준수 (pageSize 기본값 20)
                return new SearchIntent(List.of(query), null, "ETC", null, 20);
            }
            return intent;
        } catch (Exception e) {
            log.error("⚠️ [Fallback] AI 모듈 응답 불능 -> 기본 검색 모드로 전환: {}", e.getMessage());
            // ⭐️ 5개 파라미터 규격 준수 (pageSize 기본값 20)
            return new SearchIntent(List.of(query), null, "ETC", null, 20);
        }
    }

    /**
     * WebSocket 채널을 통해 검색 성공 결과 전송
     */
    private void sendResultsToUser(String correlationId, List<ProductResponse> results) {
        String destination = "/topic/products." + correlationId;
        messagingTemplate.convertAndSend(destination, results);
        log.debug("📤 [WS Push] 결과 전송 성공 | Channel: [{}]", destination);
    }

    /**
     * WebSocket 채널을 통해 에러 메시지 전송
     */
    private void sendErrorMessage(String correlationId, String errorMessage) {
        String destination = "/topic/errors." + correlationId;
        messagingTemplate.convertAndSend(destination, errorMessage);
        log.debug("📤 [WS Push] 에러 알림 전송 | Channel: [{}]", destination);
    }
}
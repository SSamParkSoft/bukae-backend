package com.java.bukae.product.consumer;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.dto.SearchTaskMessage;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.List;

/**
 * <h2>상품 검색 비동기 컨슈머</h2>
 * <p>
 * RabbitMQ 로부터 검색 작업을 수신하여 AI 분석, 외부 API 호출, 웹소켓 푸시를 수행합니다.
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
     * 상품 검색 큐 리스너
     * 1. Gemini를 이용한 검색 의도 파악
     * 2. 선택된 쇼핑몰 어댑터를 통한 API 호출
     * 3. WebSocket(STOMP)을 이용한 결과 전송
     */
    @RabbitListener(queues = "${rabbitmq.product.search.queue.name}")
    public void processSearch(SearchTaskMessage message) {
        long startTime = System.currentTimeMillis();
        String correlationId = message.correlationId();

        log.info("🚀 [Async Start] 검색 작업 수락: ID=[{}], 요청=[{}]", correlationId, message.query());

        try {
            // 1. [AI 단계] Gemini를 통한 검색 의도 분석 (키워드, 카테고리, 가격 추출)
            SearchIntent intentFromAI = analyzeIntentWithFallback(message.query());

            // 2. [병합 단계] AI 분석 결과와 프론트엔드 전달 데이터(MallType) 병합
            SearchIntent finalIntent = new SearchIntent(
                    intentFromAI.keywords(),
                    message.targetMall(),
                    intentFromAI.category(),
                    intentFromAI.maxPrice()
            );
            log.info("🧠 [AI Analysis] 분석 완료: 키워드={}, 카테고리={}, 최대가격={}",
                    finalIntent.keywords(), finalIntent.category(), finalIntent.maxPrice());

            // 3. [검색 단계] 어댑터 레지스트리를 통한 쇼핑몰 검색 수행
            log.info("🛒 [Adapter Call] 쇼핑몰 검색 실행: Mall=[{}]", finalIntent.mallType());
            List<ProductResponse> results = adapterRegistry.getAdapter(finalIntent.mallType())
                    .search(finalIntent);

            // 4. [전송 단계] WebSocket을 통한 결과 푸시 (STOMP Relay)
            sendResultsToUser(correlationId, results);

            long duration = System.currentTimeMillis() - startTime;
            log.info("✅ [Async Success] 검색 처리 완료: ID=[{}], 결과=[{}건], 소요시간=[{}ms]",
                    correlationId, results.size(), duration);

        } catch (BusinessException e) {
            log.warn("⚠️ [Business Error] 비즈니스 로직 예외 발생: ID=[{}], 사유=[{}]", correlationId, e.getMessage());
            sendErrorMessage(correlationId, e.getMessage());
        } catch (Exception e) {
            log.error("❌ [System Error] 치명적 오류 발생: ID=[{}], 에러=[{}]", correlationId, e.getMessage(), e);
            sendErrorMessage(correlationId, "서버 내부 사정으로 검색이 중단되었습니다.");
        }
    }

    /**
     * Gemini 분석 실패 시 원문 쿼리를 키워드로 사용하는 폴백 로직
     */
    private SearchIntent analyzeIntentWithFallback(String query) {
        try {
            SearchIntent intent = geminiClient.analyzeShoppingQuery(query);

            // 만약 AI가 키워드를 하나도 뽑지 못했다면 폴백 처리
            if (CollectionUtils.isEmpty(intent.keywords())) {
                log.warn("⚠️ AI가 키워드 추출에 실패하여 원문 쿼리를 사용합니다.");
                return new SearchIntent(List.of(query), null, "Unknown", null);
            }
            return intent;
        } catch (Exception e) {
            log.error("⚠️ Gemini API 장애로 인한 폴백 검색 수행: {}", e.getMessage());
            // AI 장애 시 최소한의 검색이라도 수행할 수 있도록 기본 Intent 생성
            return new SearchIntent(List.of(query), null, "Unknown", null);
        }
    }

    /**
     * 최종 검색 결과를 웹소켓 채널로 푸시
     */
    private void sendResultsToUser(String correlationId, List<ProductResponse> results) {
        String destination = "/topic/products." + correlationId;
        messagingTemplate.convertAndSend(destination, results);
        log.debug("📤 [WS Push] 결과 전송 완료: Dest=[{}]", destination);
    }

    /**
     * 처리 중 에러 발생 시 사용자에게 에러 알림 푸시
     */
    private void sendErrorMessage(String correlationId, String errorMessage) {
        String destination = "/topic/errors." + correlationId;
        messagingTemplate.convertAndSend(destination, errorMessage);
        log.debug("📤 [WS Push] 에러 알림 전송: Dest=[{}]", destination);
    }
}
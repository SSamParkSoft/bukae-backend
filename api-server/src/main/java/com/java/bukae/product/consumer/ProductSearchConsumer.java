package com.java.bukae.product.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.product.dto.*;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import com.java.bukae.gemini.service.GeminiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProductSearchConsumer {

    private final GeminiClient geminiClient;
    private final ShoppingAdapterRegistry adapterRegistry;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    @RabbitListener(queues = "${rabbitmq.product.search.queue.name}")
    public void processSearch(SearchTaskMessage message) {
        final long startTime = System.currentTimeMillis();
        final String correlationId = message.correlationId();

        try {
            SearchIntent intent = analyzeIntentWithFallback(message.query());

            SearchIntent finalIntent = new SearchIntent(
                    intent.keywords(),
                    message.targetMall().name(),
                    intent.category(),
                    intent.maxPrice(),
                    intent.pageSize()
            );

            log.info("🧠 [AI 분석 완료] ID: [{}] | 키워드: {}", correlationId, finalIntent.keywords());

            List<ProductResponse> results = adapterRegistry.getAdapter(message.targetMall())
                    .search(finalIntent, message.userTrackingId());

            // ⭐️ 웹소켓 전송 및 샘플 로깅 호출
            sendResultsToUser(correlationId, results);

            log.info("✅ [파이프라인 성공] ID: [{}] | 총 {}건 처리 완료 | 지연시간: {}ms",
                    correlationId, results.size(), System.currentTimeMillis() - startTime);

        } catch (Exception e) {
            log.error("❌ [파이프라인 에러] ID: [{}] | {}", correlationId, e.getMessage());
            sendErrorMessage(correlationId);
        }
    }

    /**
     * 📤 WebSocket 전송 및 첫 번째 데이터 샘플 로깅
     */
    private void sendResultsToUser(String correlationId, List<ProductResponse> results) {
        String destination = "/topic/products." + correlationId;

        try {
            if (!CollectionUtils.isEmpty(results)) {
                // ⭐️ [실무 포인트] 첫 번째 데이터만 샘플로 로그 출력
                ProductResponse sampleItem = results.get(0);
                String sampleJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(sampleItem);

                log.info("📡 [웹소켓 전송] 채널: [{}] | 총 건수: {}건", destination, results.size());
                log.info("📦 [전송 데이터 샘플 - 첫 번째 상품]:\n{}", sampleJson);
            } else {
                log.warn("📡 [웹소켓 전송] 검색 결과가 0건입니다. 채널: [{}]", destination);
            }
        } catch (Exception e) {
            log.warn("⚠️ [로깅 실패] 샘플 데이터 변환 중 오류 발생: {}", e.getMessage());
        }

        // 실제 전송은 전체 리스트를 보냄
        messagingTemplate.convertAndSend(destination, results);
    }

    private SearchIntent analyzeIntentWithFallback(String query) {
        try {
            SearchIntent intent = geminiClient.analyzeShoppingQuery(query);
            return (CollectionUtils.isEmpty(intent.keywords()))
                    ? new SearchIntent(List.of(query), null, "ETC", null, 20) : intent;
        } catch (Exception e) {
            return new SearchIntent(List.of(query), null, "ETC", null, 20);
        }
    }

    private void sendErrorMessage(String correlationId) {
        String destination = "/topic/errors." + correlationId;
        messagingTemplate.convertAndSend(destination, "검색 중 오류가 발생했습니다.");
    }
}
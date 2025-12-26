package com.java.bukae.product.consumer;

import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.product.dto.*;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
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

    @RabbitListener(queues = "${rabbitmq.product.search.queue.name}")
    public void processSearch(SearchTaskMessage message) {
        final long startTime = System.currentTimeMillis();
        final String correlationId = message.correlationId();

        try {
            // STEP 1: AI 분석 (폴백 포함)
            SearchIntent intent = analyzeIntentWithFallback(message.query());

            // STEP 2: 인텐트 병합 (MallType 등 반영)
            SearchIntent finalIntent = new SearchIntent(
                    intent.keywords(),
                    message.targetMall().name(),
                    intent.category(),
                    intent.maxPrice(),
                    intent.pageSize()
            );

            log.info("🧠 [AI 분석 완료] ID: [{}] | 키워드: {}", correlationId, finalIntent.keywords());

            // STEP 3: 어댑터 실행
            List<ProductResponse> results = adapterRegistry.getAdapter(message.targetMall())
                    .search(finalIntent, message.userTrackingId());

            // STEP 4: WebSocket 결과 전송
            messagingTemplate.convertAndSend("/topic/products." + correlationId, results);

            log.info("✅ [파이프라인 성공] ID: [{}] | {}건 | {}ms",
                    correlationId, results.size(), System.currentTimeMillis() - startTime);

        } catch (Exception e) {
            log.error("❌ [파이프라인 에러] ID: [{}] | {}", correlationId, e.getMessage());
            messagingTemplate.convertAndSend("/topic/errors." + correlationId, "검색 중 오류가 발생했습니다.");
        }
    }

    private SearchIntent analyzeIntentWithFallback(String query) {
        try {
            SearchIntent intent = geminiClient.analyzeShoppingQuery(query);
            if (CollectionUtils.isEmpty(intent.keywords())) {
                return new SearchIntent(List.of(query), null, "ETC", null, 20);
            }
            return intent;
        } catch (Exception e) {
            return new SearchIntent(List.of(query), null, "ETC", null, 20);
        }
    }
}
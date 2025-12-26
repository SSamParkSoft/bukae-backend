package com.java.bukae.product.consumer;

import com.java.bukae.product.dto.DetailTaskMessage;
import com.java.bukae.product.dto.ProductDetailResponse;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProductDetailConsumer {
    private final ShoppingAdapterRegistry adapterRegistry;
    private final SimpMessagingTemplate messagingTemplate;

    @RabbitListener(queues = "${rabbitmq.product.detail.queue.name}")
    public void processDetailTask(DetailTaskMessage message) {
        final String correlationId = message.correlationId();
        try {
            log.info("🚀 [Detail Pipeline] 시작 | ID: [{}], ProductID: [{}]", correlationId, message.productId());

            // 어댑터 호출 및 데이터 정제
            ProductDetailResponse detail = adapterRegistry.getAdapter(message.targetMall())
                    .fetchDetail(message.productId(), message.userTrackingId());

            // ⭐️ WebSocket 실시간 결과 푸시
            messagingTemplate.convertAndSend("/topic/detail." + correlationId, detail);

            log.info("✅ [Detail Pipeline] 처리 완료 | ID: [{}]", correlationId);
        } catch (Exception e) {
            log.error("❌ [Detail Pipeline] 실패: {}", e.getMessage());
            messagingTemplate.convertAndSend("/topic/errors." + correlationId, "상품 상세 정보 수집 실패");
        }
    }
}
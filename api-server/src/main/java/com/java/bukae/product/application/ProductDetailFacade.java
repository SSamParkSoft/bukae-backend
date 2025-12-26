package com.java.bukae.product.application;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.DetailTaskMessage;
import com.java.bukae.product.dto.ProductDetailRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductDetailFacade {

    private final RabbitTemplate rabbitTemplate;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.product.detail.routing.key}")
    private String routingKey;

    public String initiateDetailFetch(ProductDetailRequest request) {
        String correlationId = UUID.randomUUID().toString();

        DetailTaskMessage message = new DetailTaskMessage(
                correlationId,
                request.productId().trim(),
                request.targetMall(),
                request.userTrackingId()
        );

        try {
            rabbitTemplate.convertAndSend(exchangeName, routingKey, message);
            log.info("📤 [MQ] 상세 수집 작업 발행 완료 | CorrelationId: [{}]", correlationId);
        } catch (Exception e) {
            log.error("❌ [MQ] 메시지 발행 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "작업 큐 연결에 실패했습니다.");
        }

        return correlationId;
    }
}
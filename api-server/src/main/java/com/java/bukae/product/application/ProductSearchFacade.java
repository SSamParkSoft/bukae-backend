package com.java.bukae.product.application;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.SearchTaskMessage;
import com.java.bukae.product.entity.MallType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * <h2>상품 검색 파사드</h2>
 * 비즈니스 로직 조율 및 비동기 메시지 발행을 담당합니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductSearchFacade {

    private final RabbitTemplate rabbitTemplate;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.product.search.routing.key}")
    private String routingKey;

    /**
     * 검색 요청 검증 후 메시지 큐에 발행합니다.
     */
    public String initiateSearch(ProductSearchRequest request) {
        // 1. [Validation] 검색어 필수값 체크
        if (!StringUtils.hasText(request.query())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "검색어는 필수 입력 사항입니다.");
        }

        // 2. Correlation ID 및 검색 대상 몰 결정
        String correlationId = UUID.randomUUID().toString();
        MallType mallType = (request.targetMall() != null) ? request.targetMall() : MallType.ALL;

        // 3. 메시지 큐 전송용 DTO 생성
        SearchTaskMessage message = new SearchTaskMessage(
                correlationId,
                request.query().trim(),
                mallType,
                request.userTrackingId()
        );

        // 4. RabbitMQ 메시지 발행
        try {
            rabbitTemplate.convertAndSend(exchangeName, routingKey, message);
            log.info("📤 [MQ] 검색 작업 발행 완료: ID=[{}], Exchange=[{}]", correlationId, exchangeName);
        } catch (Exception e) {
            log.error("❌ [MQ] 메시지 발행 실패: {}", e.getMessage());
            // 시스템 공통 에러 코드인 EXTERNAL_API_ERROR 사용
            throw new BusinessException(ErrorCode.EXTERNAL_API_ERROR, "검색 큐 서버 연결에 실패했습니다.");
        }

        return correlationId;
    }
}
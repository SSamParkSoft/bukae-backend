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
 * <h2>상품 검색 비동기 메시지 컨슈머</h2>
 * <p>
 * 본 클래스는 RabbitMQ로부터 수신된 검색 요청을 처리하는 비동기 워커입니다.
 * 자연어 처리(LLM), 쇼핑몰 어댑터 라우팅, 실시간 결과 푸시(WebSocket)의 오케스트레이션을 담당합니다.
 * </p>
 * * <h3>주요 설계 특징</h3>
 * <ul>
 * <li><b>Reliability:</b> AI 분석 실패 시 원문 쿼리를 활용한 Self-Healing 폴백 로직 적용</li>
 * <li><b>Context Propagation:</b> 사용자별 제휴 식별자(userTrackingId)를 외부 API까지 안전하게 전달</li>
 * <li><b>Observability:</b> Correlation ID 기반의 전구간 로깅으로 분산 환경 이슈 추적 용이</li>
 * </ul>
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
     * * @param message 큐에서 수신된 검색 작업 명세 (ID, 쿼리, 대상 몰, 사용자 트래킹 ID 포함)
     */
    @RabbitListener(queues = "${rabbitmq.product.search.queue.name}")
    public void processSearch(SearchTaskMessage message) {
        final long startTime = System.currentTimeMillis();
        final String correlationId = message.correlationId();
        final String userTrackingId = message.userTrackingId();

        log.info("🚀 [Async Pipeline] 작업 수락 | ID: [{}] | Mall: [{}] | UserID: [{}]",
                correlationId, message.targetMall(), userTrackingId);

        try {
            // STEP 1: [AI Analysis] Gemini를 활용한 자연어 의도 파악 및 구조화
            // 인프라 장애에 대비하여 내부 Fallback 로직이 적용된 메서드 호출
            SearchIntent intentFromAI = analyzeIntentWithFallback(message.query());

            // STEP 2: [Intent Merge] AI 추출 데이터와 메시지 큐의 메타데이터 병합
            SearchIntent finalIntent = new SearchIntent(
                    intentFromAI.keywords(),
                    message.targetMall(),
                    intentFromAI.category(),
                    intentFromAI.maxPrice()
            );

            log.info("🧠 [AI Result] 의도 분석 완료 | Keywords: {} | Category: {}",
                    finalIntent.keywords(), finalIntent.category());

            // STEP 3: [Adapter Execution] 전략 패턴 기반의 쇼핑몰 검색 수행
            // ⭐️ 고도화 포인트: 인터페이스 규격에 맞춰 userTrackingId를 동적으로 전달
            log.info("🛒 [Adapter Call] 검색 어댑터 호출 시작 | Mall: [{}]", finalIntent.mallType());
            List<ProductResponse> results = adapterRegistry.getAdapter(finalIntent.mallType())
                    .search(finalIntent, userTrackingId);

            // STEP 4: [Real-time Delivery] STOMP 프로토콜을 이용한 실시간 클라이언트 푸시
            sendResultsToUser(correlationId, results);

            long duration = System.currentTimeMillis() - startTime;
            log.info("✅ [Pipeline Success] 전체 처리 완료 | ID: [{}] | Results: {}건 | Latency: {}ms",
                    correlationId, results.size(), duration);

        } catch (BusinessException e) {
            // 예상 가능한 비즈니스 예외 (API 제한, 잘못된 파라미터 등)
            log.warn("⚠️ [Business Warn] 처리 중단 | ID: [{}] | Reason: {}", correlationId, e.getMessage());
            sendErrorMessage(correlationId, e.getMessage());
        } catch (Exception e) {
            // 예상치 못한 시스템 장애 (네트워크 단절, NPE 등)
            log.error("❌ [System Error] 치명적 장애 발생 | ID: [{}] | Message: {}", correlationId, e.getMessage(), e);
            sendErrorMessage(correlationId, "서버 통신 중 장애가 발생했습니다. 잠시 후 다시 시도해주세요.");
        }
    }

    /**
     * AI 분석 장애 혹은 키워드 미추출 시 시스템 가용성을 보장하기 위한 폴백 로직
     * * @param query 사용자의 원문 검색어
     * @return 최소한의 검색이 가능한 SearchIntent 객체
     */
    private SearchIntent analyzeIntentWithFallback(String query) {
        try {
            SearchIntent intent = geminiClient.analyzeShoppingQuery(query);

            // AI가 의미 있는 키워드를 추출하지 못한 경우, 원문 전체를 키워드로 전환
            if (CollectionUtils.isEmpty(intent.keywords())) {
                log.warn("⚠️ [Fallback] AI 키워드 추출 실패 -> 원문 쿼리 직접 사용");
                return new SearchIntent(List.of(query), null, "ETC", null);
            }
            return intent;
        } catch (Exception e) {
            // AI API 장애(Quota 초과, 타임아웃 등) 발생 시 검색 프로세스 중단을 방지
            log.error("⚠️ [Fallback] AI 모듈 응답 불능 -> 기본 검색 모드로 전환: {}", e.getMessage());
            return new SearchIntent(List.of(query), null, "ETC", null);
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
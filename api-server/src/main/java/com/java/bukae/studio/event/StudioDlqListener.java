package com.java.bukae.studio.event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.studio.repository.StudioJobRepository;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * [DLQ(Dead Letter Queue) 전담 관리 리스너]
 * * 역할:
 * 1. RabbitMQ 컨슈머에서 최종 실패(Retry Limit 초과 등) 처리된 메시지 수거
 * 2. 실패 원인 분석 및 로그 기록 (x-death 헤더 활용)
 * 3. 관련 도메인 엔티티의 상태를 '영구 실패(FAILED)'로 마감 처리하여 사용자 대기 해소
 * 4. 관리자 채널(Slack/Monitoring)에 즉각적인 장애 전파
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StudioDlqListener {

    private final StudioJobRepository studioJobRepository;
    private final ObjectMapper objectMapper;
    private final com.java.bukae.common.notification.SlackWebhookService slackWebhookService;

    /**
     * [Work Queue DLQ 핸들러]
     * 영상 제작 요청 자체가 실패하여 Worker(Python)가 처리하지 못한 경우 호출됩니다.
     */
    @Transactional
    @RabbitListener(queues = "${rabbitmq.work.queue.name}.dlq")
    public void handleWorkQueueFailure(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();

        try {
            log.error("🚨 [DLQ-WORK] 영상 생성 요청 최종 실패 - 메시지 분석 시작");

            // 1. 실패 원인 추출 (RabbitMQ x-death 헤더 분석)
            String reason = getFailureReason(message);

            // 2. 메시지 본문에서 JobID 추출
            UUID jobId = parseJobIdFromPayload(message.getBody());

            if (jobId != null) {
                // 3. DB 상태 업데이트 (사용자 무한 대기 방지)
                studioJobRepository.findById(jobId).ifPresentOrElse(job -> {
                    log.warn("🔄 [DLQ-WORK] 작업 상태를 FAILED로 강제 전환 - JobID: {}", jobId);
                    job.fail("시스템 재시도 횟수 초과 또는 인프라 오류: " + reason);
                    studioJobRepository.save(job);
                }, () -> log.error("❌ [DLQ-WORK] DB 에서 해당 Job을 찾을 수 없음 - JobID: {}", jobId));

                // 4. 관리자 알림 발송 (Slack)
                Map<String, String> context = Map.of(
                        "Job ID", jobId.toString(),
                        "Queue", "WorkQueue (Python Worker)");
                slackWebhookService.sendWarningAlert("영상 생성 작업 최종 실패", reason, context);
            }

            // 5. DLQ 메시지 소비 확정 (Ack 를 보내야 큐에서 제거됨)
            channel.basicAck(deliveryTag, false);

        } catch (Exception e) {
            log.error("❌ [DLQ-WORK] DLQ 처리 중 치명적 예외 발생 (수동 확인 필요)", e);
            // 처리 중 에러가 나면 일단 nack 후 다시 대기하거나 로그만 남김
            channel.basicNack(deliveryTag, false, false);
        }
    }

    /**
     * [Status Queue DLQ 핸들러]
     * 영상 제작은 끝났으나 결과를 DB에 기록하는 과정에서 실패한 경우입니다. (데이터 유실 위험 최고)
     */
    @Transactional
    @RabbitListener(queues = "${rabbitmq.status.queue.name}.dlq")
    public void handleStatusQueueFailure(Message message, Channel channel) throws IOException {
        log.error("☢️ [DLQ-STATUS] 상태 업데이트 연동 실패 - 데이터 불일치 위험!");

        try {
            String payload = new String(message.getBody());
            log.error("실패한 페이로드 정보: {}", payload);

            // 상태 업데이트 실패는 비즈니스 자산(Video URL 등)이 유실될 수 있으므로
            // 일반 에러보다 높은 등급의 알림을 발송해야 합니다.
            Map<String, String> context = Map.of(
                    "Payload Snippet", payload.substring(0, Math.min(payload.length(), 200)),
                    "Queue", "StatusQueue (Result Update)");
            slackWebhookService.sendCriticalAlert("영상 결과 데이터 유실 위험", "상태 업데이트 메시지 처리 실패", context);

            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
        } catch (Exception e) {
            log.error("❌ [DLQ-STATUS] 처리 실패", e);
            channel.basicReject(message.getMessageProperties().getDeliveryTag(), false);
        }
    }

    // ================= [내부 헬퍼 메서드] =================

    /**
     * RabbitMQ가 주입한 x-death 헤더를 파싱하여 첫 번째 실패 사유를 반환합니다.
     */
    private String getFailureReason(Message message) {
        Map<String, Object> headers = message.getMessageProperties().getHeaders();
        Object xDeath = headers.get("x-death");

        // 패턴 매칭을 통해 List 여부를 확인 (타입 이레이저 때문에 List<?>로 확인)
        if (xDeath instanceof List<?> deathList && !deathList.isEmpty()) {
            Object firstEntry = deathList.get(0);

            // 내부 요소가 Map 인지 한 번 더 검증하여 타입 안정성 확보
            if (firstEntry instanceof Map<?, ?> deathMap) {
                return String.valueOf(deathMap.get("reason"));
            }
        }
        return "unknown-reason";
    }

    /**
     * 메시지 바이트 배열에서 JSON을 파싱하여 jobId를 추출합니다.
     */
    private UUID parseJobIdFromPayload(byte[] body) {
        try {
            JsonNode node = objectMapper.readTree(body);
            // DTO 구조에 따라 "jobId" 또는 "id" 필드를 확인
            if (node.has("jobId"))
                return UUID.fromString(node.get("jobId").asText());
            if (node.has("id"))
                return UUID.fromString(node.get("id").asText());
            return null;
        } catch (Exception e) {
            log.error("❌ 페이로드 파싱 실패: {}", new String(body));
            return null;
        }
    }
}
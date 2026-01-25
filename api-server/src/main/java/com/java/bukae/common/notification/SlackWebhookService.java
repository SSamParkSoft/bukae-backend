package com.java.bukae.common.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * [Slack 알림 전송 서비스]
 * <p>
 * Incoming Webhook을 통해 Slack 채널로 알림 메시지를 전송합니다.
 * 무료 플랜 호환성을 위해 단순 JSON Payload 방식을 사용합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SlackWebhookService {

    private final RestTemplate restTemplate;

    @Value("${app.slack.webhook-url:}")
    private String webhookUrl;

    /**
     * [치명적 에러 알림 전송]
     * 시스템 장애, 데이터 유실 위험 등 즉각적인 조치가 필요한 경우 사용합니다.
     *
     * @param title       알림 제목
     * @param message     상세 에러 메시지
     * @param contextInfo 추가 컨텍스트 정보 (Job ID 등)
     */
    public void sendCriticalAlert(String title, String message, Map<String, String> contextInfo) {
        sendAlert("DANGER", title, message, contextInfo);
    }

    /**
     * [일반 경고 알림 전송]
     * 비즈니스 로직 실패, 재시도 초과 등 주의가 필요한 경우 사용합니다.
     *
     * @param title       알림 제목
     * @param message     상세 내용
     * @param contextInfo 추가 컨텍스트 정보
     */
    public void sendWarningAlert(String title, String message, Map<String, String> contextInfo) {
        sendAlert("WARNING", title, message, contextInfo);
    }

    private void sendAlert(String level, String title, String message, Map<String, String> contextInfo) {
        if (!StringUtils.hasText(webhookUrl)) {
            log.warn("⚠️ [Slack] Webhook URL이 설정되지 않아 알림을 건너뜁니다. (Level: {}, Title: {})", level, title);
            return;
        }

        try {
            // Slack Incoming Webhook Payload 구조 생성
            Map<String, Object> payload = buildPayload(level, title, message, contextInfo);

            restTemplate.postForEntity(webhookUrl, payload, String.class);
            log.info("📢 [Slack] 알림 전송 성공 ({})", title);

        } catch (Exception e) {
            log.error("❌ [Slack] 알림 전송 실패", e);
        }
    }

    private Map<String, Object> buildPayload(String level, String title, String text, Map<String, String> contextInfo) {
        String color = "DANGER".equals(level) ? "#FF0000" : "#FFA500"; // Red or Orange
        String emoji = "DANGER".equals(level) ? "🚨" : "⚠️";

        // Context 정보를 문자열로 변환
        StringBuilder fieldsBuilder = new StringBuilder();
        contextInfo.forEach((k, v) -> fieldsBuilder.append(String.format("- *%s*: %s\n", k, v)));

        // 현재 시간
        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));

        // Slack Block Kit 과 호환되는 Attachment 포맷 사용 (심플 버전)
        return Map.of(
                "attachments", List.of(
                        Map.of(
                                "color", color,
                                "pretext", String.format("%s *[%s] %s*", emoji, level, title),
                                "fields", List.of(
                                        Map.of("title", "발생 시간", "value", time, "short", false),
                                        Map.of("title", "내용", "value", text, "short", false),
                                        Map.of("title", "상세 정보", "value", fieldsBuilder.toString(), "short", false)),
                                "footer", "Bukae Backend System")));
    }
}

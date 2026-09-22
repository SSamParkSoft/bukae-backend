package com.java.bukae.common.notification;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlackWebhookServiceTest {

    @Mock
    private RestTemplate restTemplate;

    @Test
    void billingNotificationUsesDedicatedWebhookAndPlainText() {
        SlackWebhookService service = new SlackWebhookService(restTemplate);
        ReflectionTestUtils.setField(service, "webhookUrl", "https://hooks.slack.test/errors");
        ReflectionTestUtils.setField(service, "billingWebhookUrl", "https://hooks.slack.test/billing");

        service.sendBillingNotification("구독 결제 완료 · 월간", Map.of("실패 사유", "<@channel>"));

        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(restTemplate).postForEntity(eq("https://hooks.slack.test/billing"), payloadCaptor.capture(), eq(String.class));
        verify(restTemplate, never()).postForEntity(eq("https://hooks.slack.test/errors"), org.mockito.ArgumentMatchers.any(), eq(String.class));
        List<?> blocks = (List<?>) payloadCaptor.getValue().get("blocks");
        Map<?, ?> text = (Map<?, ?>) ((Map<?, ?>) blocks.get(0)).get("text");
        assertThat(text.get("type")).isEqualTo("plain_text");
        assertThat(text.get("text").toString()).contains("구독 결제 완료 · 월간", "실패 사유: <@channel>");
    }

    @Test
    void missingBillingWebhookDoesNotFallBackToErrorChannel() {
        SlackWebhookService service = new SlackWebhookService(restTemplate);
        ReflectionTestUtils.setField(service, "webhookUrl", "https://hooks.slack.test/errors");

        service.sendBillingNotification("구독 해지 신청", Map.of());

        verify(restTemplate, never()).postForEntity(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(), eq(String.class));
    }

    @Test
    void billingWebhookFailureDoesNotEscape() {
        SlackWebhookService service = new SlackWebhookService(restTemplate);
        ReflectionTestUtils.setField(service, "billingWebhookUrl", "https://hooks.slack.test/billing");
        when(restTemplate.postForEntity(eq("https://hooks.slack.test/billing"), org.mockito.ArgumentMatchers.any(), eq(String.class)))
                .thenThrow(new RestClientException("timeout"));

        assertThatCode(() -> service.sendBillingNotification("환불 완료", Map.of("환불 금액", "15,900원")))
                .doesNotThrowAnyException();
    }

    @Test
    void sendCriticalAlert_shouldSkipWhenWebhookUrlIsBlank() {
        SlackWebhookService service = new SlackWebhookService(restTemplate);

        service.sendCriticalAlert("장애", "내용", Map.of("TraceId", "trace-1"));

        verify(restTemplate, never()).postForEntity(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(), eq(String.class));
    }

    @Test
    void sendWarningAlert_shouldPostExpectedPayload() {
        SlackWebhookService service = new SlackWebhookService(restTemplate);
        ReflectionTestUtils.setField(service, "webhookUrl", "https://hooks.slack.test/services/abc");

        service.sendWarningAlert("비즈니스 예외 발생", "상세 메시지", Map.of("TraceId", "trace-1"));

        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(restTemplate).postForEntity(
                eq("https://hooks.slack.test/services/abc"),
                payloadCaptor.capture(),
                eq(String.class)
        );
        List<?> attachments = (List<?>) payloadCaptor.getValue().get("attachments");
        @SuppressWarnings("unchecked")
        Map<String, Object> attachment = (Map<String, Object>) attachments.get(0);
        assertThat(attachment).containsEntry("color", "#FFA500");
        assertThat(attachment.get("pretext").toString()).contains("WARNING", "비즈니스 예외 발생");
    }

    @Test
    void sendCriticalAlert_shouldSwallowRestTemplateFailures() {
        SlackWebhookService service = new SlackWebhookService(restTemplate);
        ReflectionTestUtils.setField(service, "webhookUrl", "https://hooks.slack.test/services/abc");
        when(restTemplate.postForEntity(
                eq("https://hooks.slack.test/services/abc"),
                org.mockito.ArgumentMatchers.any(),
                eq(String.class)
        )).thenThrow(new RestClientException("timeout"));

        assertThatCode(() -> service.sendCriticalAlert("장애", "내용", Map.of("TraceId", "trace-1")))
                .doesNotThrowAnyException();
    }

    @Test
    void sendCriticalAlert_shouldAcceptNullMessageAndContext() {
        SlackWebhookService service = new SlackWebhookService(restTemplate);
        ReflectionTestUtils.setField(service, "webhookUrl", "https://hooks.slack.test/services/abc");

        assertThatCode(() -> service.sendCriticalAlert("장애", null, null))
                .doesNotThrowAnyException();

        verify(restTemplate).postForEntity(
                eq("https://hooks.slack.test/services/abc"),
                org.mockito.ArgumentMatchers.any(),
                eq(String.class)
        );
    }
}

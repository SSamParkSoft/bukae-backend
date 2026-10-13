package com.java.bukae.exception;

import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.project.admission.PublicAdmissionBusyException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.util.ContentCachingRequestWrapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class GlobalExceptionHandlerTest {

    @Mock
    private SlackWebhookService slackWebhookService;

    @Test
    void publicAdmissionBusy_returnsRetryable503WithoutCriticalAlert() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(slackWebhookService);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/reference-analyses");

        ResponseEntity<ErrorResponse> response = handler.handlePublicAdmissionBusy(
                new PublicAdmissionBusyException(), request);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PUBLIC_ADMISSION_BUSY");
        assertThat(response.getBody().getPath()).isEqualTo("/api/v1/reference-analyses");
        verifyNoInteractions(slackWebhookService);
    }

    @Test
    void handleBusinessException_shouldNotAlertExpected4xxByDefault() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(slackWebhookService);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");

        ResponseEntity<ErrorResponse> response = handler.handleBusinessException(
                new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN),
                request
        );

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        verifyNoInteractions(slackWebhookService);
    }

    @Test
    void handleBusinessException_shouldSendCriticalAlertForServerSideBusinessException() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(slackWebhookService);
        ContentCachingRequestWrapper request = cachedJsonRequest(
                "POST",
                "/api/v1/projects/storage",
                null,
                "{\"clientSecret\":\"top-secret\"}"
        );

        handler.handleBusinessException(
                new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "Supabase Storage 설정이 없습니다."),
                request
        );

        ArgumentCaptor<Map<String, String>> contextCaptor = ArgumentCaptor.forClass(Map.class);
        verify(slackWebhookService).sendCriticalAlert(
                eq("서버성 비즈니스 예외 발생"),
                contains("Supabase Storage"),
                contextCaptor.capture()
        );
        assertThat(contextCaptor.getValue().get("Request Payload")).isEqualTo("(disabled)");
    }

    @Test
    void handleBusinessException_shouldAllow4xxAlertWhenExplicitlyEnabled() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(slackWebhookService);
        ReflectionTestUtils.setField(handler, "business4xxAlertEnabled", true);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/projects");

        handler.handleBusinessException(
                new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "fixture id는 필수입니다."),
                request
        );

        verify(slackWebhookService).sendWarningAlert(
                eq("비즈니스 예외 발생"),
                contains("fixture id"),
                any(Map.class)
        );
    }

    @Test
    void handleBusinessException_shouldMaskSensitivePayloadFieldsWhenExplicitlyEnabled() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(slackWebhookService);
        ReflectionTestUtils.setField(handler, "includeRequestPayloadInSlackAlert", true);
        ContentCachingRequestWrapper request = cachedJsonRequest(
                "POST",
                "/api/v1/projects/storage",
                null,
                "{\"clientSecret\":\"top-secret\",\"nested\":{\"accessToken\":\"inner-token\",\"serviceRoleKey\":\"service-role\"}}"
        );

        handler.handleBusinessException(
                new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "Supabase Storage 설정이 없습니다."),
                request
        );

        ArgumentCaptor<Map<String, String>> contextCaptor = ArgumentCaptor.forClass(Map.class);
        verify(slackWebhookService).sendCriticalAlert(
                eq("서버성 비즈니스 예외 발생"),
                contains("Supabase Storage"),
                contextCaptor.capture()
        );

        assertThat(contextCaptor.getValue().get("Request Payload"))
                .contains("\"clientSecret\":\"***\"")
                .contains("\"accessToken\":\"***\"")
                .contains("\"serviceRoleKey\":\"***\"")
                .doesNotContain("top-secret")
                .doesNotContain("inner-token")
                .doesNotContain("service-role");
    }

    @Test
    void handleBusinessException_shouldMaskSensitiveQueryParametersInSlackContext() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(slackWebhookService);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        request.setQueryString("access_token=leaked-token&mode=rotate&client_secret=other-secret");

        handler.handleBusinessException(
                new BusinessException(ErrorCode.SERVER_CONFIG_ERROR, "refresh 인증 실패"),
                request
        );

        ArgumentCaptor<Map<String, String>> contextCaptor = ArgumentCaptor.forClass(Map.class);
        verify(slackWebhookService).sendCriticalAlert(
                eq("서버성 비즈니스 예외 발생"),
                contains("refresh 인증 실패"),
                contextCaptor.capture()
        );

        assertThat(contextCaptor.getValue().get("API"))
                .contains("access_token=***")
                .contains("client_secret=***")
                .contains("mode=rotate")
                .doesNotContain("leaked-token")
                .doesNotContain("other-secret");
    }

    private ContentCachingRequestWrapper cachedJsonRequest(String method, String uri, String queryString, String body) {
        MockHttpServletRequest rawRequest = new MockHttpServletRequest(method, uri);
        rawRequest.setContentType("application/json");
        rawRequest.setCharacterEncoding(StandardCharsets.UTF_8.name());
        rawRequest.setContent(body.getBytes(StandardCharsets.UTF_8));
        rawRequest.setQueryString(queryString);
        ContentCachingRequestWrapper wrapper = new ContentCachingRequestWrapper(rawRequest);
        try {
            wrapper.getInputStream().readAllBytes();
        } catch (Exception e) {
            throw new IllegalStateException("failed to cache request body for test", e);
        }
        return wrapper;
    }
}

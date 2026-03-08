package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class GeminiProcessorTest {

    @Mock
    private RestTemplate restTemplate;

    private ObjectMapper objectMapper = new ObjectMapper();

    private GeminiProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new GeminiProcessor(restTemplate, objectMapper);
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    @DisplayName("sendRequest: MDC에 TraceID가 있으면 헤더에 추가되어야 한다")
    void sendRequest_ShouldInjectTraceId_WhenPresentInMDC() {
        // given
        String traceId = "test-trace-id";
        MDC.put(MdcConstants.TRACE_ID, traceId);

        GeminiRequest request = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder()
                        .parts(List.of(GeminiRequest.Part.fromText("Test")))
                        .build()))
                .build();

        GeminiResponse mockResponse = new GeminiResponse();
        GeminiResponse.Candidate candidate = new GeminiResponse.Candidate(
                new GeminiResponse.Content(List.of(new GeminiResponse.Part("Result")), "model"),
                "STOP", Collections.emptyList());
        mockResponse.setCandidates(List.of(candidate));

        given(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(GeminiResponse.class)))
                .willReturn(ResponseEntity.ok(mockResponse));

        // when
        processor.sendRequest(request, "key", "url", "test");

        // then
        ArgumentCaptor<HttpEntity> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).exchange(anyString(), eq(HttpMethod.POST), captor.capture(), eq(GeminiResponse.class));

        HttpEntity entity = captor.getValue();
        assertThat(entity.getHeaders().getFirst("X-Request-ID")).isEqualTo(traceId);
    }

    @Test
    @DisplayName("extractTextFromResponse: 정상적인 응답에서 텍스트를 추출해야 한다")
    void extractTextFromResponse_ShouldReturnText_WhenResponseIsNormal() {
        // given
        String expectedText = "Generated Content";
        GeminiResponse.Part part = new GeminiResponse.Part(expectedText);
        GeminiResponse.Content content = new GeminiResponse.Content(List.of(part), "model");
        GeminiResponse.Candidate candidate = new GeminiResponse.Candidate(content, "STOP", Collections.emptyList());
        GeminiResponse response = new GeminiResponse();
        response.setCandidates(List.of(candidate));

        // when
        String result = processor.extractTextFromResponse(response);

        // then
        assertThat(result).isEqualTo(expectedText);
    }

    @Test
    @DisplayName("extractTextFromResponse: Safety Block 발생 시 예외를 던져야 한다")
    void extractTextFromResponse_ShouldThrowException_WhenSafetyBlocked() {
        // given
        GeminiResponse.Candidate candidate = new GeminiResponse.Candidate(
                new GeminiResponse.Content(List.of(new GeminiResponse.Part("")), "model"),
                "SAFETY",
                List.of(new GeminiResponse.SafetyRating("HARM_CATEGORY_HATE_SPEECH", "HIGH")));
        GeminiResponse response = new GeminiResponse();
        response.setCandidates(List.of(candidate));

        // when & then
        assertThatThrownBy(() -> processor.extractTextFromResponse(response))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.GEMINI_SAFETY_BLOCK);
    }

    @Test
    @DisplayName("extractTextFromResponse: 응답이 비어있으면 예외를 던져야 한다")
    void extractTextFromResponse_ShouldThrowException_WhenResponseIsEmpty() {
        // given
        GeminiResponse response = new GeminiResponse();
        response.setCandidates(Collections.emptyList());

        // when & then
        assertThatThrownBy(() -> processor.extractTextFromResponse(response))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AI_RESPONSE_EMPTY);
    }
}

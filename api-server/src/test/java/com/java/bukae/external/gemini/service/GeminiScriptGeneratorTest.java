package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.GeminiConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.coupang.CoupangProductResponse;
import com.java.bukae.studio.entity.ShortsScriptType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class GeminiScriptGeneratorTest {

        @Mock
        private GeminiProcessor processor;
        @Mock
        private GeminiGroundingService groundingService;

        private GeminiScriptGenerator generator;
        private ObjectMapper objectMapper;

        @BeforeEach
        void setUp() {
                objectMapper = new ObjectMapper();
                GeminiConfig config = new GeminiConfig();
                GeminiConfig.ApiKey apiKey = new GeminiConfig.ApiKey();
                apiKey.setKey("test-key");
                config.setApi(apiKey);
                GeminiConfig.Model model = new GeminiConfig.Model();
                model.setId("gemini-pro");
                config.setModel(model);

                generator = new GeminiScriptGenerator(processor, groundingService, objectMapper, config);
        }

        @Test
        @DisplayName("generateScript: Prompt Injection 방지를 위해 입력 데이터가 JSON으로 직렬화되어야 한다")
        void generateScript_ShouldUseJsonContext() {
                // given
                ProductResponse product = CoupangProductResponse.builder()
                                .title("Test Product")
                                .salePrice(10000L).currency("KRW")
                                .mallName("Coupang")
                                .build();
                List<String> analyses = List.of("Scene 1");
                ShortsScriptType type = ShortsScriptType.UNEXPECTED_TIP;

                // Mock Processor Response
                GeminiResponse mockResponse = new GeminiResponse();
                GeminiResponse.Candidate candidate = new GeminiResponse.Candidate(
                                new GeminiResponse.Content(List.of(new GeminiResponse.Part("[\"Draft Script\"]")),
                                                "model"),
                                "STOP",
                                Collections.emptyList());
                mockResponse.setCandidates(List.of(candidate));

                given(processor.sendRequest(any(GeminiRequest.class), anyString(), anyString(), anyString()))
                                .willReturn(mockResponse);
                // [Stub added] processor.extractTextFromResponse must return text for the flow
                // to continue
                given(processor.extractTextFromResponse(any(GeminiResponse.class))).willReturn("[\"Draft Script\"]");

                given(processor.parseScriptResponse(anyString(), any(Integer.class)))
                                .willReturn(List.of("Draft Script"));
                given(groundingService.searchProductInfo(any(), anyString()))
                                .willReturn("Grounding Info");

                // when
                generator.generateScript(product, analyses, type);

                // then
                ArgumentCaptor<GeminiRequest> captor = ArgumentCaptor.forClass(GeminiRequest.class);
                verify(processor).sendRequest(captor.capture(), anyString(), anyString(), anyString());

                List<GeminiRequest> requests = captor.getAllValues();
                GeminiRequest scriptRequest = requests.get(0);
                String prompt = scriptRequest.getContents().get(0).getParts().get(0).getText();

                assertThat(prompt).contains("### 📦 입력 데이터 (Secure JSON Context)");
                assertThat(prompt).contains("\"productName\":\"Test Product\""); // JSON Serialized check
        }

        @Test
        @DisplayName("Safety Block 발생 시 예외가 전파되어야 한다")
        void shouldPropagateException_WhenSafetyBlocked() {
                // given
                ProductResponse product = CoupangProductResponse.builder().title("Product").build();
                int sceneCount = 1;
                GeminiResponse mockResponse = new GeminiResponse();

                given(processor.sendRequest(any(GeminiRequest.class), anyString(), anyString(), anyString()))
                                .willReturn(mockResponse);

                given(groundingService.searchProductInfo(any(), anyString()))
                                .willReturn("Info");

                // [Refactoring Verification] Processor throws, Generator propagates
                given(processor.extractTextFromResponse(any(GeminiResponse.class)))
                                .willThrow(new BusinessException(ErrorCode.GEMINI_SAFETY_BLOCK));

                // when & then
                assertThatThrownBy(
                                () -> generator.generateUserVideoScript(product, sceneCount,
                                                ShortsScriptType.UNEXPECTED_TIP))
                                .isInstanceOf(BusinessException.class)
                                .extracting("errorCode")
                                .isEqualTo(ErrorCode.GEMINI_SAFETY_BLOCK);
        }
}

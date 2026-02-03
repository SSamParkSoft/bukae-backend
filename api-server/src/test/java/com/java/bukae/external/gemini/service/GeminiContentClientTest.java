package com.java.bukae.external.gemini.service;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.studio.entity.ShortsScriptType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class GeminiContentClientTest {

        @Mock
        private GeminiScriptGenerator scriptGenerator;
        @Mock
        private GeminiVisionAnalyzer visionAnalyzer;
        @Mock
        private GeminiMetadataGenerator metadataGenerator;
        @Mock
        private GeminiGroundingService groundingService;

        @InjectMocks
        private GeminiContentClient client;

        @Test
        @DisplayName("generateScript: ScriptGenerator에게 위임해야 한다")
        void generateScript_ShouldDelegateToScriptGenerator() {
                // given
                ProductResponse product = null; // Mock object not needed for verify
                List<String> analyses = List.of("Scene 1");
                ShortsScriptType type = ShortsScriptType.UNEXPECTED_TIP;

                // when
                client.generateScript(product, analyses, type);

                // then
                verify(scriptGenerator).generateScript(product, analyses, type);
        }

        @Test
        @DisplayName("generateVideoTitle: MetadataGenerator에게 위임해야 한다")
        void generateVideoTitle_ShouldDelegateToMetadataGenerator() {
                // given
                String desc = "desc";
                String script = "script";

                // when
                client.generateVideoTitle(desc, script);

                // then
                verify(metadataGenerator).generateVideoTitle(desc, script);
        }

        @Test
        @DisplayName("analyzeImage: VisionAnalyzer에게 위임해야 한다")
        void analyzeImage_ShouldDelegateToVisionAnalyzer() {
                // given
                String imageUrl = "http://image.url";
                String desc = "product desc";

                // when
                client.analyzeImage(imageUrl, desc);

                // then
                verify(visionAnalyzer).analyzeImage(imageUrl, desc);
        }

        @Test
        @DisplayName("searchProductInfo: GroundingService에게 위임해야 한다")
        void searchProductInfo_ShouldDelegateToGroundingService() {
                // given
                ProductResponse product = null;
                String topic = "topic";

                // when
                client.searchProductInfo(product, topic);

                // then
                verify(groundingService).searchProductInfo(product, topic);
        }
}

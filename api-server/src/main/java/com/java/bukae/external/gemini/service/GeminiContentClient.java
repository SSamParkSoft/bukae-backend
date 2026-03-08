package com.java.bukae.external.gemini.service;

import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.studio.entity.ShortsScriptType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * <h2>Gemini 콘텐츠 클라이언트 (Facade)</h2>
 * <p>
 * Google Gemini API를 활용하여 영상 제작에 필요한 다양한 창의적 콘텐츠를 생성하는 서비스입니다.
 * <br>
 * <b>Refactoring Note:</b><br>
 * 기존의 비대한 클래스(Monolithic Class)를 기능별로 분리하여 <b>Facade 패턴</b>을 적용했습니다.
 * 실제 로직은 각 하위 컴포넌트({@link GeminiScriptGenerator}, {@link GeminiVisionAnalyzer},
 * etc.)가 담당하며,
 * 이 클래스는 클라이언트({@link com.java.bukae.studio.service.ScriptService})에 대한 단일 진입점
 * 역할만 수행합니다.
 * </p>
 *
 * <h3>주요 기능 (Delegated)</h3>
 * <ul>
 * <li><b>대본 생성:</b> {@link GeminiScriptGenerator}</li>
 * <li><b>촬영 가이드:</b> {@link GeminiScriptGenerator}</li>
 * <li><b>메타데이터:</b> {@link GeminiMetadataGenerator}</li>
 * <li><b>이미지 분석:</b> {@link GeminiVisionAnalyzer}</li>
 * <li><b>Grounding:</b> {@link GeminiGroundingService}</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GeminiContentClient {

        private final GeminiScriptGenerator scriptGenerator;
        private final GeminiVisionAnalyzer visionAnalyzer;
        private final GeminiMetadataGenerator metadataGenerator;
        private final GeminiGroundingService groundingService;

        // =================================================================================
        // 1. 대본 생성 (Script Generation) -> GeminiScriptGenerator
        // =================================================================================

        public List<String> generateScript(
                        ProductResponse product,
                        List<String> imageAnalyses,
                        ShortsScriptType scriptType) {
                return scriptGenerator.generateScript(product, imageAnalyses, scriptType);
        }

        public List<GeminiResponse.ScriptOnlySegment> generateUserEditScriptOnly(
                        ProductResponse product,
                        ShortsScriptType scriptType) {
                return scriptGenerator.generateUserEditScriptOnly(product, scriptType);
        }

        public List<GeminiResponse.ScriptSegment> generateUserEditGuide(
                        ProductResponse product,
                        ShortsScriptType scriptType,
                        List<com.java.bukae.studio.dto.response.UserEditScriptResponse> previousScripts) {
                return scriptGenerator.generateUserEditGuide(product, scriptType, previousScripts);
        }

        // =================================================================================
        // 2. 메타데이터 생성 (Metadata Generation) -> GeminiMetadataGenerator
        // =================================================================================

        public String generateVideoTitle(String desc, String script) {
                return metadataGenerator.generateVideoTitle(desc, script);
        }

        public String generateVideoDescription(String desc, String script) {
                return metadataGenerator.generateVideoDescription(desc, script);
        }

        public String generateVideoHashtags(String desc, String script) {
                return metadataGenerator.generateVideoHashtags(desc, script);
        }

        // =================================================================================
        // 3. 이미지 분석 (Vision Analysis) -> GeminiVisionAnalyzer
        // =================================================================================

        public String analyzeImage(String imageUrl, String productDescription) {
                return visionAnalyzer.analyzeImage(imageUrl, productDescription);
        }

        // =================================================================================
        // 4. 상품 정보 검색 (Grounding) -> GeminiGroundingService
        // =================================================================================

        public String searchProductInfo(ProductResponse product, String fallbackTopic) {
                return groundingService.searchProductInfo(product, fallbackTopic);
        }
}

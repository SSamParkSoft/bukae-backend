package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.external.gemini.service.GeminiProcessor.ImagePayload;
import com.java.bukae.studio.entity.ShortsScriptType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * <h2>Gemini 콘텐츠 클라이언트</h2>
 * <p>
 * 영상 대본 작성, 타이틀/설명 생성, 이미지 분석 등
 * <b>크리에이티브 콘텐츠 제작</b>에 특화된 AI 기능을 제공합니다.
 * </p>
 */
@Slf4j
@Service
public class GeminiContentClient {

    private final GeminiProcessor processor;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String modelId;

    private static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
            new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_MEDIUM_AND_ABOVE"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_MEDIUM_AND_ABOVE"));

    public GeminiContentClient(
            GeminiProcessor processor,
            ObjectMapper objectMapper,
            @Value("${gemini.api.key}") String apiKey,
            @Value("${gemini.model.id}") String modelId) {
        this.processor = processor;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.modelId = modelId;
    }

    private String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
    }

    // =================================================================================
    // 1. 대본 생성 (Script Generation)
    // =================================================================================

    public List<String> generateScript(
            String productDescription,
            List<String> imageAnalyses,
            ShortsScriptType scriptType) {
        log.info("📝 [AI 통합 대본 생성] 컨셉: {}, 장면 수: {}건",
                scriptType.getTitle(), imageAnalyses.size());

        StringBuilder storyboardBuilder = new StringBuilder();
        for (int i = 0; i < imageAnalyses.size(); i++) {
            storyboardBuilder.append(
                    String.format("[장면 %d 화면]: %s%n", i + 1, imageAnalyses.get(i)));
        }

        // ShortsScriptType의 상세 가이드 가져오기
        ShortsScriptType.ScriptGuide guide = scriptType.getGuide();

        String prompt = """
                당신은 '천재적인 숏폼 광고 카피라이터'입니다.
                제공된 [레퍼런스 대본]의 스타일을 완벽하게 모방하여, 주어진 장면들에 맞는 15초 분량의 대본을 작성하세요.

                ### 🚨 핵심 제약 사항 (Strict Constraints)
                1. **총 영상 길이**: **15초 내외** (절대 원칙)
                2. **장면당 분량**: **1 Scene = 1 Sentence** (한 장면당 딱 한 문장만)
                3. **호흡감**: 짧고 간결하게 치고 빠져야 합니다. (각 문장은 읽었을 때 2~3초 분량)
                4. **오프닝**: 반드시 제공된 **Opening Phrase**로 시작하세요.

                ---

                ### 🎭 제작 가이드 (Style Guide)
                - **컨셉**: %s
                - **말투**: %s
                - **구조**: %s
                - **오프닝 멘트**: "%s"

                ### 💠 레퍼런스 대본 (Few-Shot Example)
                **AI는 아래 대본의 '맛'과 '흐름'을 그대로 따라해야 합니다.**
                ```
                %s
                ```

                ---

                ### 📝 작성 지침
                1. 위 [레퍼런스 대본]의 문체, 단어 선택, 문장 길이를 벤치마킹하세요.
                2. 제공된 [이미지 분석] 내용을 바탕으로 대사 내용을 구성하되, 이미지를 묘사하지 말고 **이미지가 의미하는 바(스토리)**를 말하세요.
                3. **총 %d개의 장면**이므로, 정확히 **%d개의 문장**으로 완성하세요.

                ---

                ### 📦 입력 데이터
                - 상품 정보: %s
                - 장면 수: %d개
                - 시각적 참고 자료:
                %s

                ---

                ### 📤 출력 형식 (Strict JSON Array)
                [
                  { "scene": 1, "script": "오프닝 멘트 (가이드 준수)" },
                  { "scene": 2, "script": "전개 (간결한 한 문장)" },
                  ...
                  { "scene": N, "script": "클로징 (구매 유도)" }
                ]
                """.formatted(
                guide.concept(),
                guide.tone(),
                guide.structure(),
                guide.openingPhrase(),
                guide.exampleScript(), // Few-shot Example
                imageAnalyses.size(),
                imageAnalyses.size(),
                productDescription,
                imageAnalyses.size(),
                storyboardBuilder.toString());

        String jsonResponse = callGeminiText(prompt, true, 0.4f, "컨셉별 통합 대본 생성"); // 창의성을 위해 온도(Temperature) 값을 약간 상향 조정
        return processor.parseScriptResponse(jsonResponse, imageAnalyses.size());
    }

    public List<GeminiResponse.ScriptSegment> generateUserVideoScript(
            String productDescription,
            int sceneCount,
            ShortsScriptType scriptType) {

        ShortsScriptType.ScriptGuide guide = scriptType.getGuide();

        String prompt = """
                당신은 '숏폼 영상 연출 감독'입니다.
                상품 정보를 바탕으로 사용자가 직접 촬영할 수 있는 **[촬영 가이드(Shot List)]**와 **[나레이션]**을 기획하세요.

                ### 🚨 핵심 제약 사항
                1. **총 영상 길이**: 15초 내외.
                2. **장면 수**: 정확히 **%d개** 장면.
                3. **촬영 가이드**: 일반인이 스마트폰으로 쉽게 찍을 수 있는 구체적인 행동 지침을 주세요.
                4. **시간 배분**: 나레이션 길이에 맞춰 각 장면의 적절한 지속 시간(초)을 할당하세요.

                ---

                ### 🎭 연출 가이드
                - **컨셉**: %s
                - **톤앤매너**: %s
                - **오프닝**: "%s"

                ### 📦 입력 데이터
                - 상품 정보: %s

                ### 📤 출력 형식 (Strict JSON Array)
                [
                  {
                    "scene": 1,
                    "script": "나레이션 (오프닝 멘트)",
                    "actionGuide": "제품을 들고 흔드는 모습 (바스트 샷)",
                    "duration": 3.0
                  },
                  ...
                ]
                """.formatted(
                sceneCount,
                guide.concept(),
                guide.tone(),
                guide.openingPhrase(),
                productDescription);

        String jsonResponse = callGeminiText(prompt, true, 0.7f, "사용자 비디오 대본 생성");

        // Processor의 기존 parse 로직을 재사용하거나, 새로운 파싱 로직 필요.
        // 여기서는 Processor에 위임하지 않고 직접 파싱하거나, Processor를 확장해야 함.
        // 일단 반환 타입을 맞추기 위해 GeminiProcessor의 내부 클래스나 DTO를 활용해야 하는데,
        // ScriptSegment가 현재 내부 클래스인지 확인 필요. 일단 로직 흐름상 여기 둠.
        // 만약 ScriptSegment가 public static이 아니면 직접 파싱해야 함.
        // Processor.parseScriptResponse는 List<String>만 반환하므로 부적합.
        // 따라서 여기서 직접 파싱해서 반환하거나, Processor에 새 메소드 추가 필요.

        // 편의상 이 메소드는 Controller/Service에서 호출 시 raw List<ScriptSegment>를 리턴한다고 가정하고,
        // 실제 구현은 Processor에 위임하는게 깔끔함.

        return processor.parseUserVideoScriptResponse(jsonResponse);
    }

    // =================================================================================
    // 2. 메타데이터 생성 (Title/Hashtags/Description)
    // =================================================================================

    public String generateVideoTitle(String desc, String script) {
        String prompt = """
                당신은 100만 유튜버의 썸네일 전략가입니다. 클릭률(CTR)을 폭발시킬 수 있는 제목을 작성하세요.
                - 목표: 호기심 유도, 이득 강조, 짧고 강렬함.
                - 규칙: 20자 이내, 이모지 1개 포함, 제목 텍스트만 출력.
                - 컨텍스트: 상품[%s], 대본[%s]
                """.formatted(desc, script);

        return callGeminiText(prompt, false, 0.8f, "영상 제목 생성");
    }

    public String generateVideoDescription(String desc, String script) {
        String prompt = """
                당신은 SNS 마케팅 전문가입니다. 영상의 노출 알고리즘을 최적화하고 구매를 유도하는 상세 설명을 작성하세요.

                ### 작성 규칙 (필독):
                1. **절대 마크다운(Markdown) 기법을 사용하지 마세요.** (예: **, ##, __ 등 사용 금지)
                2. 강조하고 싶은 부분은 마크다운 대신 적절한 이모지(✅, 🚀, ✨ 등)를 사용하세요.
                3. 문단 사이에는 반드시 빈 줄을 두어 모바일 가독성을 극대화하세요.
                4. 첫 줄은 시선을 끄는 후킹 문구로 시작하고, 하단에는 강력한 행동 유도(CTA)를 포함하세요.

                ### 구성 요소:
                - 첫 줄: 영상 내용을 요약하는 강력한 한 줄.
                - 본문: 상품의 핵심 장점들을 개행을 활용하여 나열.
                - 하단: "프로필 링크 확인" 등 행동 유도.

                ### 데이터:
                - 상품 정보: %s
                - 대본 내용: %s

                ### 출력 형식:
                사설 없이 개행과 텍스트, 이모지만으로 구성된 본문만 출력하세요.
                """.formatted(desc, script);

        return callGeminiText(prompt, false, 0.7f, "상세 설명 생성");
    }

    public String generateVideoHashtags(String desc, String script) {
        String prompt = """
                당신은 소셜 미디어 알고리즘 전문가입니다. 노출 범위를 극대화할 해시태그 10-12개를 추출하세요.
                - 전략: 메가 키워드 30%%, 타겟 키워드 50%%, 바이럴 키워드 20%% 조합.
                - 규칙: '#' 포함, 공백 구분, 사설 없이 해시태그 리스트만 출력.
                - 데이터: %s / %s
                """.formatted(desc, script);

        return callGeminiText(prompt, false, 0.6f, "해시태그 생성");
    }

    // =================================================================================
    // 3. 이미지 분석 (Multi-modal)
    // =================================================================================

    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("🖼️ [AI 이미지 분석] URL: {}", imageUrl);
        GeminiProcessor.ImagePayload payload = processor.downloadImage(imageUrl);

        // [프롬프트 고도화] 단순 묘사를 넘어 영상 제작용 메타데이터 추출 요청
        String prompt = """
                당신은 **'쇼핑 쇼츠(Shorts) 전문 비주얼 디렉터'**입니다.
                제공된 이미지를 분석하여 영상 제작에 필요한 핵심 메타데이터를 추출하세요.

                ### 🎯 분석 목표
                이미지의 시각적 요소뿐만 아니라, 이 장면이 시청자에게 주는 **'감정'**과 **'마케팅 소구 포인트'**를 찾아야 합니다.

                ### 📋 입력 정보
                - 상품명/설명: %s

                ### 📤 출력 형식 (Strict JSON)
                {
                  "description": "이미지의 객관적인 시각적 묘사 (20자 내외)",
                  "mood": "이미지가 주는 분위기나 감정 (예: 따뜻함, 긴박함, 고급스러움)",
                  "marketingHook": "이 장면을 통해 어필할 수 있는 상품의 장점이나 문제 해결 포인트",
                  "overlayText": "이 장면 위에 띄우면 좋을 짧은 자막 추천 (5자 이내)"
                }
                """.formatted(productDescription);

        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder()
                        .parts(List.of(GeminiRequest.Part.fromText(prompt),
                                GeminiRequest.Part.fromImage(payload.mimeType(), payload.base64Data())))
                        .build()))
                .generationConfig(GeminiRequest.GenerationConfig.builder()
                        .temperature(0.4f) // 분석은 다소 정확해야 하므로 낮춤
                        .responseMimeType("application/json") // JSON 강제
                        .build())
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        try {
            GeminiResponse response = processor.sendRequest(requestBody, apiKey, getApiUrl(), "이미지 정밀 분석");
            String jsonText = extractTextFromResponse(response);

            // JSON 파싱 후 기존 문자열 반환 규격("묘사" 형태)에 맞춰 포맷팅
            // (ScriptService가 String을 기대하므로 내부적으로 정보를 합쳐서 반환)
            JsonNode root = objectMapper.readTree(processor.extractJsonObject(jsonText));

            String desc = root.path("description").asText("설명 없음");
            String mood = root.path("mood").asText("-");
            String hook = root.path("marketingHook").asText("-");
            String overlay = root.path("overlayText").asText("");

            // [문자열 포맷 전략]
            // 대본 생성 프롬프트(generateScript)에 원본 그대로 전달될 것이므로,
            // AI가 이해하기 쉬운 Key-Value 형태로 재조립하여 반환한다.
            return String.format("""
                    - 시각적 묘사: %s
                    - 분위기/감정: %s
                    - 마케팅 포인트: %s
                    - 추천 자막: "%s"
                    """, desc, mood, hook, overlay).trim();

        } catch (Exception e) {
            log.warn("⚠️ [이미지 분석 파싱 실패] Raw Text로 대체합니다.", e);
            // JSON 파싱 실패 시, 혹시 모를 텍스트 응답이라도 반환 시도
            return "이미지 분석 데이터 추출 실패 (기본 묘사 모드)";
        }
    }

    // =================================================================================
    // Helper Methods
    // =================================================================================

    private String callGeminiText(String prompt, boolean isJson, float temp, String task) {
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(
                        GeminiRequest.Content.builder().parts(List.of(GeminiRequest.Part.fromText(prompt))).build()))
                .generationConfig(GeminiRequest.GenerationConfig.builder()
                        .temperature(temp).maxOutputTokens(8192)
                        .responseMimeType(isJson ? "application/json" : null).build())
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        return extractTextFromResponse(processor.sendRequest(requestBody, apiKey, getApiUrl(), task)).trim();
    }

    private String extractTextFromResponse(GeminiResponse response) {
        try {
            return response.getCandidates().get(0).getContent().getParts().get(0).getText();
        } catch (Exception e) {
            log.error("❌ 응답 텍스트 추출 실패: {}", e.getMessage());
            return "";
        }
    }
}

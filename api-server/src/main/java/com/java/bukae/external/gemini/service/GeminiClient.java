package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.studio.entity.ShortsScriptType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * <h2>Google Gemini API 비즈니스 클라이언트</h2>
 * <p>
 * 프롬프트 설계 및 AI 업무 도메인 로직을 담당합니다. 저수준 처리는 Processor에 위임합니다.
 * </p>
 */
@Slf4j
@Service
public class GeminiClient {

    private final GeminiProcessor processor;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String modelId;

    private static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
            new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_ONLY_HIGH"),
            new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH")
    );

    public GeminiClient(
            GeminiProcessor processor,
            ObjectMapper objectMapper,
            @Value("${gemini.api.key}") String apiKey,
            @Value("${gemini.model.id}") String modelId
    ) {
        this.processor = processor;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.modelId = modelId;
    }

    private String getApiUrl() {
        return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
    }

    public SearchIntent analyzeShoppingQuery(String userQuery) {
        log.info("🔍 [AI 검색 분석] 시작: [{}]", userQuery);
        String prompt = """
            당신은 '글로벌 이커머스 검색 최적화(SEO) 전문가'입니다.
            사용자의 검색어를 분석하여 AliExpress 에서 본체 상품이 가장 잘 노출될 파라미터를 생성하세요.
            
            ### 지침:
            1. keywords:
               - [영문 보강 키워드 리스트]와 [한글 핵심 명사]를 포함하세요.
               - 본체 상품임을 명시하는 단어들을 조합하세요. (예: "노트북" -> "Laptop", "Computer", "Notebook")
            2. sort:
               - 기본값은 "VOLUME_DESC"(인기순)입니다.
               - 사용자가 '싼 순서', '최저가'를 언급하면 "SALE_PRICE_ASC"를 사용하세요.
            3. minPrice (중요):
               - 해당 상품이 '액세서리(가방, 케이스 등)'일 수 없는 최소 본체 가격을 추정하여 숫자로 넣으세요.
               - 예: 노트북(200000), 이어폰(15000). 특별한 추정이 어려우면 null.
            
            ### 사용자 요청: "%s"
            
            ### 출력 형식 (JSON):
            {
              "keywords": ["English Primary", "English Secondary", "한글 핵심"],
              "sort": "VOLUME_DESC",
              "minPrice": 200000,
              "maxPrice": null,
              "pageSize": 20
            }
            """.formatted(userQuery);

        try {
            String jsonText = callGeminiText(prompt, true, 0.1f, "쇼핑 의도 분석");
            return objectMapper.readValue(processor.extractJsonObject(jsonText), SearchIntent.class);
        } catch (Exception e) {
            log.error("❌ [AI 검색 분석] 장애 발생 - 폴백 모드 전환");
            return new SearchIntent(List.of(userQuery), "VOLUME_DESC", null, null, 20);
        }
    }

    /**
     * 장면별 이미지 분석 결과를 기반으로
     * Shorts/Reels/TikTok용 대본을 생성한다.
     */
    public List<String> generateScript(
            String productDescription,
            List<String> imageAnalyses,
            ShortsScriptType scriptType
    ) {
        log.info("📝 [AI 통합 대본 생성] 컨셉: {}, 장면 수: {}건",
                scriptType.getTitle(), imageAnalyses.size());

        StringBuilder storyboardBuilder = new StringBuilder();
        for (int i = 0; i < imageAnalyses.size(); i++) {
            storyboardBuilder.append(
                    String.format("[장면 %d 화면]: %s%n", i + 1, imageAnalyses.get(i))
            );
        }

        String prompt = """
            당신은 숏폼(Shorts, Reels, TikTok) 시장을 씹어먹는 '천재 카피라이터'이자 '영상 감독'입니다.
            제공된 [장면별 시각 데이터]를 바탕으로, 시청자의 뇌에 박히는 유기적인 슬라이드쇼 대본을 작성하세요.
            
            ### 1. 필독: 스타일 가이드 (Persona)
            - **컨셉**: %s
            - **핵심 지침**: %s
            - **오프닝 강제**: 영상의 첫 문장은 반드시 "%s" 느낌으로 시작하거나 이 문구를 적절히 변형하여 강력하게 후킹하세요.
            
            ### 2. 작성 원칙 (Strict Rules)
            - **장면 연결성(Flow)**: 슬라이드가 넘어갈 때 말이 툭툭 끊기지 않도록 컨셉에 맞는 전환어를 사용하여 장면 간의 이음새를 매끄럽게 만드세요.
            - **시각적 동기화(Sync)**: 각 나레이션은 반드시 해당 [장면 화면]에 묘사된 내용과 연관이 되면 좋습니다. (화면에 없는 허구의 묘사 금지)
            - **길이 제어**: 장면당 1~2문장 이내로 짧고 강렬하게 작성하세요.
            - **금지 사항**: 이모지 절대 사용 금지, 마크다운 기법(**, # 등) 사용 금지.
            
            ### 3. 입력 데이터
            - **상품 정보**: %s
            - **장면별 시각 데이터 (타임라인)**:
            %s
            
            ### 4. 출력 형식 (Strict JSON Array)
            반드시 아래 JSON 포맷으로만 응답하세요.
            [
              { "scene": 1, "script": "오프닝 후킹 멘트" },
              { "scene": 2, "script": "연결되는 상세 설명" }
            ]
            """.formatted(
                scriptType.getTitle(),
                scriptType.getPromptInstruction(),
                scriptType.getOpeningPhrase(),
                productDescription,
                storyboardBuilder.toString()
        );

        String jsonResponse = callGeminiText(prompt, true, 0.3f, "컨셉별 통합 대본 생성");
        return processor.parseScriptResponse(jsonResponse, imageAnalyses.size());
    }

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

    public String analyzeImage(String imageUrl, String productDescription) {
        log.info("🖼️ [AI 이미지 분석] URL: {}", imageUrl);
        GeminiProcessor.ImagePayload payload = processor.downloadImage(imageUrl);

        String prompt = String.format("이 사진은 '%s' 상품의 장면입니다. 시각적 특징을 2문장 내외로 묘사하세요.", productDescription);

        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder()
                        .parts(List.of(GeminiRequest.Part.fromText(prompt),
                                GeminiRequest.Part.fromImage(payload.mimeType(), payload.base64Data())))
                        .build()))
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        return extractTextFromResponse(processor.sendRequest(requestBody, apiKey, getApiUrl(), "이미지 분석"));
    }

    private String callGeminiText(String prompt, boolean isJson, float temp, String task) {
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(GeminiRequest.Content.builder().parts(List.of(GeminiRequest.Part.fromText(prompt))).build()))
                .generationConfig(GeminiRequest.GenerationConfig.builder()
                        .temperature(temp).maxOutputTokens(2048)
                        .responseMimeType(isJson ? "application/json" : null).build())
                .safetySettings(DEFAULT_SAFETY_SETTINGS)
                .build();

        return extractTextFromResponse(processor.sendRequest(requestBody, apiKey, getApiUrl(), task)).trim();
    }

    private String extractTextFromResponse(GeminiResponse response) {
        return response.getCandidates().get(0).getContent().getParts().get(0).getText();
    }
}
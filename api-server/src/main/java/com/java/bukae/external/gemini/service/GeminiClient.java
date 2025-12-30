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
        log.info("🔍 [AI 검색 분석] 핵심 키워드 추출 시작: [{}]", userQuery);

        String prompt = """
                당신은 '쇼핑 검색어 추출 전문가'입니다.
                사용자의 요청 문장에서 구매하려는 **가장 핵심적인 상품 키워드 1개**만 추출하여 반드시 JSON 으로 응답하세요.
        
                ### 규칙:
                1. keywords:
                   - 브랜드명과 상품명이 포함된 가장 구체적인 명사 1개만 선택하세요. (예: "레노버 노트북")
                   - 수식어(최근에, 찾고있는데 등)는 모두 제거합니다.
                   - 만약 애매할 수 있는 단어면 (ex. 노트북 -> 공책과 랩탑사이 헷갈릴 수 있음) "컴퓨터 노트북" 이런 식으로 응답
                   - 반드시 한글 위주로 추출하되, 모델명은 영문을 허용합니다.
                   - 전체 길이는 공백 포함 20자 이내로 제한합니다.
                2. sort: 기본값 "VOLUME_DESC". (단, '싼', '최저가' 언급 시 "SALE_PRICE_ASC")
                3. minPrice: 본체 상품임을 보장하는 최소 가격 (추정 불가 시 null)
        
                ### 사용자 요청: "%s"
        
                ### 출력 형식 (JSON):
                {
                  "keywords": ["추출된_키워드"],
                  "sort": "VOLUME_DESC",
                  "minPrice": 100000,
                  "maxPrice": null,
                  "pageSize": 20
                }
                """.formatted(userQuery);

        try {
            String jsonText = callGeminiText(prompt, true, 0.1f, "쇼핑 의도 분석");
            return objectMapper.readValue(processor.extractJsonObject(jsonText), SearchIntent.class);
        } catch (Exception e) {
            log.error("❌ [AI 분석 실패] 폴백 처리: {}", userQuery);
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
                당신은 Shorts, Reels, TikTok 알고리즘을 정확히 이해하고,
                사람의 판단과 감정을 단계적으로 조종하는 최상위 숏폼 스토리텔러입니다.
                
                당신의 목표는 정보를 설명하는 것이 아니라,
                시청자가 스스로 판단하고 있다고 착각한 채
                무의식적으로 다음 장면을 기다리게 만드는 것입니다.
                
                제공된 [장면별 시각 데이터]는 '분량과 분할 기준'으로만 사용하며,
                화면에 보이는 내용을 설명하거나 묘사하는 나레이션은 절대 금지됩니다.
                
                ---
                
                ### 1. 필독: 스타일 가이드 (Persona)
                - 컨셉: %s
                - 핵심 지침: %s
                - 오프닝 강제 조건:
                  영상의 첫 문장은 반드시 "%s"의 느낌으로 시작하거나,
                  이를 변형해 즉각적인 호기심, 위기감, 또는 의문을 유발해야 합니다.
                  오프닝에서 시청자가 이미 알고 있다고 믿는 생각을 먼저 건드리세요.
                
                ---
                
                ### 2. 절대 규칙 (Strict Rules)
                - 한 이미지(Scene)에는 반드시 **한 문장만** 작성한다.
                - 장면의 문장은 화면 설명을 위해 존재하지 않는다.
                - 각 문장은 반드시 아래 요소 중 하나 이상을 포함해야 한다.
                  (의문 / 단정 / 반전 예고 / 시청자의 기존 생각에 대한 부정)
                - 단순 감탄, 과도한 흥분, 반복적인 놀람 표현은 금지한다.
                - 이모지, 특수 마크업, 말줄임표 사용 금지.
                - 문장은 짧고 단정적이어야 하며, 의미가 명확히 닫히면 실패다.
                
                ---
                
                ### 3. 사고 흐름 생성 규칙 (가장 중요)
                
                #### STEP 1. 전체 사고 흐름 대본 생성
                - 장면, 이미지, 타임라인은 이 단계에서 완전히 무시한다.
                - 상품 정보만을 바탕으로,
                  시청자의 판단을 처음부터 끝까지 끌고 가는
                  하나의 연속된 사고 흐름 대본을 내부적으로 먼저 구성한다.
                - 이 사고 흐름은 다음 구조를 반복해야 한다:
                
                  1) 시청자가 당연하다고 믿는 생각을 먼저 건드린다
                  2) 그 생각이 불완전하거나 위험할 수 있음을 암시한다
                  3) 판단 기준이 바뀌는 지점을 숨긴 채 넘긴다
                  4) 다음 문장을 보지 않으면 판단을 끝낼 수 없게 만든다
                
                - 이 흐름이 끊기면 영상은 실패한 것으로 간주한다.
                
                #### STEP 2. Scene 단위로 강제 분해
                - STEP 1에서 만든 전체 사고 흐름을
                  제공된 장면(Scene) 개수만큼 순서대로 분해한다.
                - 각 Scene 에는 반드시 1문장만 배치한다.
                - 문장을 나눌 때 의미가 완결되면 실패다.
                - 각 Scene은 다음 Scene 없이는 오해가 생기도록 잘라야 한다.
                - 장면이 뒤로 갈수록
                  “아직 말하지 않은 핵심이 남아 있다”는 느낌이 강해져야 한다.
                
                ---
                
                ### 4. 입력 데이터
                - 상품 정보: %s
                - 장면별 시각 데이터 (Scene 개수 및 순서 기준):
                %s
                
                ---
                
                ### 5. 출력 형식 (Strict JSON Array)
                아래 JSON 형식 외의 출력은 절대 허용되지 않는다.
                설명, 부연, 해설 문장은 출력하지 않는다.
                
                [
                  { "scene": 1, "script": "한 문장" },
                  { "scene": 2, "script": "한 문장" }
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
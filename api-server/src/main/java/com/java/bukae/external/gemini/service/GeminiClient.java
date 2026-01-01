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
      new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH"));

  public GeminiClient(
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

  public SearchIntent analyzeShoppingQuery(String userQuery) {
    log.info("🔍 [AI 검색 분석] 핵심 키워드 추출 시작: [{}]", userQuery);

    String prompt = """
        당신은 '글로벌 쇼핑 검색어 최적화 전문가'입니다.
        사용자의 모호한 요청에서 **쇼핑몰(알리익스프레스/쿠팡) 검색 API에 최적화된 파라미터**를 추출하세요.

        ### 핵심 전략 (Dual-Language Search):
        1. **keywords (Legacy Fallback)**:
           - 기존 호환성을 위해 한국어 키워드를 리스트로 제공.

        2. **koreanKeyword (For Coupang)**:
           - 한국 쇼핑몰(쿠팡)에 최적화된 "한국어 복합 명사"를 1개 추출하세요.
           - 브랜드+모델명+핵심속성 (예: "로지텍 G304 무선 마우스")
           - **주의**: "가성비", "저렴한" 등의 추상적 형용사는 제거하고 구체적 모델명이나 카테고리를 명시하세요.

        3. **englishKeyword (For AliExpress)**:
           - 글로벌 쇼핑몰(알리익스프레스)에 최적화된 "Clean English Keyword"를 1개 추출하세요.
           - **[치명적 오검색 방지]**: "Fresh", "Green", "Cute", "Style" 같은 **모호한 형용사를 절대 금지**합니다. (양말, 코스튬, 장난감 등이 검색됨)
           - **반드시 '명사 + 명확한 카테고리' 형태**로 조합하세요.
           - (Bad) "Fresh Green Cabbage" (X -> 'Green' 색상의 양말이 나옴)
           - (Good) "Cabbage Vegetable" (O -> 식품/모형) 또는 "Dried Cabbage" (O)
           - (Bad) "Cute Mouse" (X) -> (Good) "Computer Wireless Mouse" (O)

        4. **정렬 및 가격 필터**:
           - **정렬**: 기본적으로 "LAST_VOLUME_DESC" (판매량순).
           - **가격**: 1000원 미만의 부품/액세서리를 거르기 위해 `minPrice`를 1500원 이상으로 설정.

        ### 🎯 Few-Shot Calibration (정답 예시를 따라하세요):

        **Case 1: 모호한 단어 (양배추 -> 양말/코스튬 오인 방지)**
        Customer: "양배추"
        AI Output: {
          "keywords": ["양배추"],
          "koreanKeyword": "신선한 양배추 채소",
          "englishKeyword": "Fresh Cabbage Vegetable",
          "sort": "LAST_VOLUME_DESC",
          "minPrice": 3000
        }

        **Case 2: 기계/도구 혼동 (육포 -> 식품 건조기 오인 방지)**
        Customer: "육포"
        AI Output: {
          "keywords": ["육포"],
          "koreanKeyword": "맛있는 소고기 육포 간식",
          "englishKeyword": "Beef Jerky Snack",
          "sort": "LAST_VOLUME_DESC",
          "minPrice": 2000
        }

        **Case 3: 상황 묘사 제거 (캠핑 -> 장비 오인 방지)**
        Customer: "캠핑 의자 추천좀"
        AI Output: {
          "keywords": ["캠핑 의자"],
          "koreanKeyword": "가성비 접이식 캠핑 의자",
          "englishKeyword": "Portable Folding Camping Chair",
          "sort": "LAST_VOLUME_DESC",
          "minPrice": 10000
        }

        **Case 4: 동음이의어 (김 -> 성씨/Steam 오인 방지)**
        Customer: "맛있는 김"
        AI Output: {
          "keywords": ["김"],
          "koreanKeyword": "광천김 조미김 세트",
          "englishKeyword": "Roasted Seaweed Snack",
          "sort": "LAST_VOLUME_DESC",
          "minPrice": 5000
        }

        ### 사용자 요청: "%s"

        ### 출력 형식 (Strict JSON):
        {
          "keywords": ["한국어 대표 키워드"],
          "koreanKeyword": "한국어 검색어 (쿠팡용)",
          "englishKeyword": "English Search Term (AliExpress용)",
          "sort": "LAST_VOLUME_DESC",
          "minPrice": 1500,
          "maxPrice": null,
          "pageSize": 20
        }
        """
        .formatted(userQuery);

    try {
      String jsonText = callGeminiText(prompt, true, 0.1f, "쇼핑 의도 분석");
      return objectMapper.readValue(processor.extractJsonObject(jsonText), SearchIntent.class);
    } catch (Exception e) {
      log.error("❌ [AI 분석 실패] 폴백 처리: {}", userQuery);
      return new SearchIntent(List.of(userQuery), userQuery, userQuery,
          List.of(new SearchIntent.KeywordPair(userQuery, userQuery)),
          "VOLUME_DESC", null, null, 20);
    }
  }

  /**
   * 장면별 이미지 분석 결과를 기반으로
   * Shorts/Reels/TikTok용 대본을 생성한다.
   */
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

    String prompt = """
        당신은 '천재적인 숏폼 광고 카피라이터'입니다.
        단순한 정보 전달자가 아니라, **"재미"와 "구매 욕구"를 동시에 폭발시키는 1분 영상 대본**을 작성하세요.

        ### 🚀 핵심 목표
        1. **상품을 팔아야 합니다**: 제공된 [상품 정보]를 분석하여 가장 매력적인 세일즈 포인트를 찾으세요.
        2. **재미가 있어야 합니다**: 지루한 설명은 죄악입니다. 틱톡/릴스 감성으로 위트 있게 비틀거나, 솔직한 리액션, 또는 반전 유머를 섞으세요.
        3. **이미지는 거들 뿐**: 제공된 [이미지 분석]은 참고만 하세요. 이미지가 '책상'이라고 해서 "책상이 있습니다"라고 하면 해고입니다.
           - 이미지가 '책상'이면 본질적으로 "야근의 무덤인가, 성공의 발판인가?" 같은 대사가 나와야 합니다.
        4. **영상 흐름 주도**: 이미지가 대본을 따라오게 만드세요. 대본의 기승전결이 시각적 순서보다 우선합니다.

        ---

        ### 🎭 절대적 페르소나 지침 (Persona: %s)
        **[중요] 아래 지침은 이 프롬프트의 다른 모든 규칙보다 우선합니다.**
        당신의 원래 AI 자아를 버리고, 아래 설정된 인격에 100%% 빙의하십시오.

        %s

        - **오프닝 강제 조건**: 반드시 "%s"의 느낌으로 시작하여 0.1초 만에 시선을 고정시킬 것.

        ---

        ### 📝 대본 작성 3단계 (Thinking Process)

        **STEP 1. 상품의 'Core Hook' 찾기**
        - 이 상품이 없었을 때의 고통(Pain Point)이나, 가졌을 때의 쾌감(Benefit)을 극적으로 과장하거나 비트세요.

        **STEP 2. 기승전결 스토리라인 설계 (이미지 무시)**
        - 도입(Hook): "이거 아직도 모르는 사람 있음?" 또는 충격적인 질문.
        - 전개(Build-up): 기존의 문제점 제기 혹은 공감 유도.
        - 절정(Reveal): 상품 등장 및 해결 (여기서 핵심 장점 어필).
        - 결말(Call to Action): "더 늦기 전에 프로필 링크!", "품절 임박, 서두르세요!" 등 강력한 행동 유도.

        **STEP 3. 장면(Scene)에 리듬감 있게 배분 (Time Limit: 20초)**
        - **이 영상은 무조건 20초 안에 끝나야 합니다.** (매우 빠른 숏폼 호흡)
        - 총 %d개의 장면에 배분하되, 각 Scene당 **딱 1문장** 입니다.
        - 한 문장을 읽을 때 **2~3초를 절대 넘기면 안 됩니다.** (늘어지는 서술어 금지)
        - 이미지가 어색해도 대본의 속도감으로 밀고 나가세요.

        ---

        ### 📦 입력 데이터
        - 상품 정보: %s
        - 장면 수: %d개
        - 시각적 참고 자료:
        %s

        ---

        ### 📤 출력 형식 (Strict JSON Array)
        [
          { "scene": 1, "script": "오프닝 멘트 (강렬하게)" },
          { "scene": 2, "script": "빌드업 (공감 유도)" },
          ...
          { "scene": N, "script": "클로징 (구매 유도)" }
        ]
        """.formatted(
        scriptType.getTitle(),
        scriptType.getPromptInstruction(),
        scriptType.getOpeningPhrase(),
        imageAnalyses.size(),
        productDescription,
        imageAnalyses.size(),
        storyboardBuilder.toString());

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
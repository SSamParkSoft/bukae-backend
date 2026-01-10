package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import com.java.bukae.external.gemini.dto.GeminiResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.studio.entity.ShortsScriptType;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collections;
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
  private final com.java.bukae.external.aliexpress.service.AliCategoryService aliCategoryService;

  private static final List<GeminiRequest.SafetySetting> DEFAULT_SAFETY_SETTINGS = List.of(
      new GeminiRequest.SafetySetting("HARM_CATEGORY_DANGEROUS_CONTENT", "BLOCK_ONLY_HIGH"),
      new GeminiRequest.SafetySetting("HARM_CATEGORY_HATE_SPEECH", "BLOCK_ONLY_HIGH"),
      new GeminiRequest.SafetySetting("HARM_CATEGORY_HARASSMENT", "BLOCK_ONLY_HIGH"),
      new GeminiRequest.SafetySetting("HARM_CATEGORY_SEXUALLY_EXPLICIT", "BLOCK_ONLY_HIGH"));

  public GeminiClient(
      GeminiProcessor processor,
      ObjectMapper objectMapper,
      @Value("${gemini.api.key}") String apiKey,
      @Value("${gemini.model.id}") String modelId,
      com.java.bukae.external.aliexpress.service.AliCategoryService aliCategoryService) {
    this.processor = processor;
    this.objectMapper = objectMapper;
    this.apiKey = apiKey;
    this.modelId = modelId;
    this.aliCategoryService = aliCategoryService;
  }

  private String getApiUrl() {
    return "https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent";
  }

  public SearchIntent analyzeCoupangStrategy(String userQuery) {
    log.info("🔍 [AI 분석] Coupang 전략 실행: [{}]", userQuery);

    String prompt = """
        당신은 '대한민국 2040 트렌드 세터'입니다.
        사용자의 요청을 분석하여 **쿠팡(Coupang)**에서 검색할 최적의 **'한국어 키워드'**를 추출하세요.

        ### 🚨 사고 규칙 (Rules)
        1. **한국 정서 집중**: "비 오는 날" -> "파전/막걸리/우산" 등 한국인 관점의 연관 상품을 찾으세요.
        2. **키워드 단순화**: 검색 정확도를 위해 복잡한 문장보다는 **'명사형 키워드'** 위주로 추출하세요.
        3. **단일 키워드 전략**: API 요청 제한을 고려하여, 검색 의도를 모두 포괄하는 **'가장 대표적인 단 하나의 키워드'**만 추출하세요.

        ### 출력 형식 (Strict JSON)
        {
          "keywordPairs": [
             {"kr": "대표 키워드 1개 (한국어)", "en": null}
          ],
          "sort": "LAST_VOLUME_DESC",
          "minPrice": null,
          "aliCategoryIds": null
        }

        ### 사용자 요청: "%s"
        """.formatted(userQuery);

    return executeAnalysis(prompt, userQuery, "Coupang 분석", 0.7f);
  }

  public SearchIntent analyzeAliStrategy(String userQuery) {
    log.info("🔍 [AI 분석] AliExpress 전략 실행 (Dual-Keyword Strategy): [{}]", userQuery);

    List<String> rootCategories = aliCategoryService.getRootCategoryNames();
    String categoryListStr = String.join(", ", rootCategories);

    String prompt = """
        당신은 **'대한민국 2030/40대의 감성과 트렌드를 완벽히 파악한 쇼핑 에디터'**입니다.
        사용자의 숨은 의도를 읽어내어 알리익스프레스에서 검색할 **'2개의 상호 보완적인 키워드'**와 **'최적 카테고리'**를 선정하세요.

        ### 🚨 사고 규칙 (Dual-Keyword Strategy)
        1. **키워드 이원화 전략 (2개 필수)**:
           - **Keyword 1 (Main)**: 사용자의 요청에 가장 부합하는 정석적인 상품 (예: "비 오는 날" -> **"해물파전"**)
           - **Keyword 2 (Alternative)**: Keyword 1과 **같은 카테고리** 내에서 선택할 수 있는 **다른 대안** (예: "비 오는 날" -> **"감자전"** 또는 **"김치전"**)
           - *절대 금지: 메인 상품과 다른 카테고리의 파생 상품(술, 컵, 우비 등)은 노이즈가 되므로 절대 추천하지 마세요.*
        2. **검색어 최적화**:
           - 복잡한 문장보다는 명확한 **'명사형 키워드'**가 검색 품질이 좋습니다.
        3. **카테고리 매칭 (Strict)**:
           - 아래 목록 중 상품과 가장 연관성이 높은 것을 **'단 하나만'** 정확히 선택하세요.
           - (목록에 없는 단어 창조 금지)

        ### 📥 카테고리 목록
        [%s]

        ### 출력 형식 (Strict JSON)
        {
          "keywords": ["키워드1 (Main)", "키워드2 (Alternative)"],
          "targetCategoryName": "선택한 카테고리 명칭"
        }

        ### 사용자 요청: "%s"
        """
        .formatted(categoryListStr, userQuery);

    try {
      String jsonText = callGeminiText(prompt, true, 0.4f, "AliExpress 분석");
      com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(processor.extractJsonObject(jsonText));

      // [Parsing] Dual Keywords
      List<String> keywords = new java.util.ArrayList<>();
      if (root.has("keywords") && root.get("keywords").isArray()) {
        root.get("keywords").forEach(node -> keywords.add(node.asText()));
      }
      if (keywords.isEmpty()) {
        keywords.add(root.path("keyword").asText(userQuery)); // Fallback
      }

      String categoryName = root.path("targetCategoryName").asText("");
      List<Long> categoryIds = aliCategoryService.getCategoryFamilyIds(categoryName);

      if (categoryIds.isEmpty()) {
        log.warn("⚠️ [Ali AI] 카테고리 미매칭 ('{}') -> 전체 검색", categoryName);
      } else {
        log.info("🎯 [Ali AI] 전략 수립: '{}' + Keywords {} -> ID {}개 타겟팅", categoryName, keywords, categoryIds.size());
      }

      // [Mapping] Convert to KeywordPairs for Adapter
      List<SearchIntent.KeywordPair> pairs = keywords.stream()
          .map(k -> new SearchIntent.KeywordPair(k, null))
          .collect(java.util.stream.Collectors.toList());

      return new SearchIntent(
          keywords, keywords.get(0), null,
          pairs, // Dual Keywords Passed Here
          "LAST_VOLUME_DESC", null, null, null,
          categoryIds);

    } catch (Exception e) {
      log.error("❌ [AI 분석 실패] AliExpress 폴백 처리: {}", userQuery, e);
      return createFallbackIntent(userQuery);
    }
  }

  // Coupang 분석 등에서 사용하는 공통 메서드 (유지)
  private SearchIntent executeAnalysis(String prompt, String userQuery, String taskName, float temperature) {
    try {
      String jsonText = callGeminiText(prompt, true, temperature, taskName);
      return objectMapper.readValue(processor.extractJsonObject(jsonText), SearchIntent.class);
    } catch (Exception e) {
      log.error("❌ [AI 분석 실패] {} 폴백 처리: {}", taskName, userQuery);
      return createFallbackIntent(userQuery);
    }
  }

  /**
   * [AI Semantic Filtering] 검색 결과 재순위화/필터링
   * 단순 키워드 매칭이 아닌, 사용자의 '의도'에 부합하는 상품만 선별합니다.
   */
  public List<Long> filterRelevantItems(String userQuery, List<com.java.bukae.product.dto.AliSearchRawItem> items) {
    if (items == null || items.isEmpty())
      return Collections.emptyList();

    log.info("🧠 [AI Filter] {}개 항목에 대해 의미론적 필터링(Re-ranking)을 요청합니다...", items.size());

    StringBuilder itemListBuilder = new StringBuilder();
    items.forEach(item -> {
      // [Token Optimization] 제목이 너무 길면 자릅니다. (알리는 제목에 스팸성 키워드가 많음)
      String title = item.getProductTitle();
      if (title != null && title.length() > 80) {
        title = title.substring(0, 80) + "...";
      }
      itemListBuilder.append(String.format("- [%d] %s\n", item.getProductId(), title));
    });

    // 너무 길어지면 자름 (Token Limit 방지) - 대략 50개면 충분함
    String itemListStr = itemListBuilder.length() > 10000 ? itemListBuilder.substring(0, 10000)
        : itemListBuilder.toString();

    String prompt = """
        당신은 **'쇼핑 검수관'**입니다.
        사용자의 검색 의도에 맞지 않는 엉뚱한 상품(Noisy Items)을 제거하고, **유효한 상품의 ID 목록**만 반환하세요.

        ### 🛑 검수 기준
        1. **사용자 의도**: "%s"
        2. **필터링 대상**:
           - 사용자의 검색 의도와 전혀 관계없는 상품
           - 카테고리가 완전히 다른 상품
           - 단, **'사용자 의도와의 연관성'이 조금이라도 있다면 유지**

        ### 📥 상품 목록
        %s

        ### 출력 형식 (Strict JSON Array of IDs)
        {
          "validIds": [123456, 789012, ...]
        }
        """
        .formatted(userQuery, itemListStr);

    try {
      // 필터링은 빠르고 정확해야 하므로 Temperature 낮게 설정
      String jsonText = callGeminiText(prompt, true, 0.1f, "AI Re-ranking");
      com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(processor.extractJsonObject(jsonText));

      List<Long> validIds = new java.util.ArrayList<>();
      if (root.has("validIds") && root.get("validIds").isArray()) {
        root.get("validIds").forEach(node -> validIds.add(node.asLong()));
      }

      log.info("✅ [AI Filter] {}개 중 {}개 유효 상품 식별 완료", items.size(), validIds.size());
      return validIds;

    } catch (Exception e) {
      log.warn("⚠️ [AI Filter] 필터링 중 오류 발생 (전체 허용 Fallback): {}", e.getMessage());
      // 오류 시 안전하게 전체 리스트의 ID를 반환 (필터링 실패로 인한 결과 0건 방지)
      return items.stream().map(com.java.bukae.product.dto.AliSearchRawItem::getProductId)
          .collect(java.util.stream.Collectors.toList());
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

        **STEP 3. 장면(Scene)에 리듬감 있게 배분 (Time Limit: 15초)**
        - **이 영상은 1.25배속 재생을 전제로 최종 15초 안에 끝나야 합니다.** (초고속 도파민 호흡)
        - 총 %d개의 장면에 배분하되, 각 Scene당 **딱 1문장** 입니다.
        - 1.25배속임을 감안하여, 한 문장이 **정배속 기준 3초 내외**가 되도록 작성하세요. (늘어지는 서술어 금지)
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

  private SearchIntent createFallbackIntent(String userQuery) {
    return new SearchIntent(List.of(userQuery), userQuery, userQuery,
        List.of(new SearchIntent.KeywordPair(userQuery, userQuery)),
        "VOLUME_DESC", null, null, null, null);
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
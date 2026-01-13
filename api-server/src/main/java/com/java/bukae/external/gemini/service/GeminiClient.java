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
        4. **가격대 분석**: 사용자의 예산(예: "3만원대", "5만원 이하")을 분석하여 `minPrice`, `maxPrice`를 추출하세요. (없으면 null)

        ### 출력 형식 (Strict JSON)
        {
          "keywordPairs": [
             {"kr": "대표 키워드 1개 (한국어)", "en": null}
          ],
          "sort": "LAST_VOLUME_DESC",
          "minPrice": 30000,
          "maxPrice": 40000,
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
        당신은 **'자연어 -> 검색 키워드 변환에 특화된 Search Keyword Extractor'**입니다.
        사용자의 문장을 읽고, 실제 쇼핑몰 검색창에 입력할 **'핵심 명사 조합'**만을 정제하여 추출하십시오.
        문장이나 의도를 창작하지 말고, **사용자가 언급한 단어(명사)**를 기반으로 검색어를 조립하십시오.

        ### 🧠 5-Step Keyword Extraction Pipeline (내면의 사고 - 출력 금지)
        1. **명사 추출**: 사용자 입력에서 모든 명사를 분리하십시오.
        2. **노이즈 제거**: 감정 표현("심심해", "좋은"), 서술어("놀기", "할 때"), 불필요한 관형사("뭔가")를 제거하십시오.
        3. **분류(Classification)**: 남은 명사를 다음 3가지로 분류하십시오.
           - **Target**: 누구를 위한 것인가? (예: 고양이, 수험생, 아이)
           - **Item**: 무엇을 찾는가? (예: 장난감, 마우스, 블록)
           - **Attribute**: 어떤 속성인가? (예: 자동, 무소음, 원목)
        4. **안전성 검증(Safety Lock)**:
           - *Rule*: Item 단독 사용 금지. 반드시 `Target + Item` 형태로 결합하십시오. (예: "낚시대" -> "고양이 낚시대")
           - *Constraint*: "혼자" 같은 상황 묘사는 '자동/전동' 같은 기능적 속성으로만 변환 허용. 그 외 창작 금지.
        5. **최종 조합**: `[Target] + [Attribute] + [Item]` 형태로 키워드 완성.

        ### 🚫 Keyword Hallucination Ban (창작 금지)
        1. **없는 개념 생성 금지**: 사용자가 "허리 아파"라고 했다고 "인체공학 의자"를 유추하지 마십시오. 사용자가 요구한 "방석"이 있다면 "방석"만 검색하십시오.
        2. **단어 추가 제한**: 단어 추가는 오직 **'검색 안전성(동음이의어 방지)'** 목적일 때만 허용됩니다. (예: "마우스" -> "컴퓨터 마우스")
        3. **과잉 해석 금지**: "여행 갈 때"를 "목베개"로 바꾸지 마십시오. 사용자가 상품을 특정하지 않았다면 "여행 용품"으로 검색하십시오.

        ### 🛡️ 검색어 구조 (Extraction Scope)
        1. **Keyword 1 (Broad)**:
           - 사용자 입력에 존재하는 단어 중 가장 포괄적인 **'상품군 명사'**를 선택하십시오. (예: "고양이 장난감")
        2. **Keyword 2, 3 (Specific)**:
           - 입력된 **[명사] + [속성]**의 조합입니다.
           - 만약 속성이 없다면, 가장 안전한(보편적인) 연관 검색어를 하나만 허용합니다.

        3. **카테고리 매칭 (Safe-First)**:
           - '물건 종류(Item)'보다 **'대상(Target)'**이 속한 카테고리를 최우선으로 선택하세요.
           - *예시*: "고양이 장난감" -> '반려동물 용품(Pet Products)'(O)
           - **[카테고리 목록]**에 있는 명칭을 정확히 사용하십시오.

        4. **가격대 분석**: 사용자의 예산(예: "3만원대", "5만원 이하")을 분석하여 `minPrice`, `maxPrice`를 추출하세요.

        ### 📥 카테고리 목록
        [%s]

        ### 출력 형식 (Strict JSON)
        {
          "keywords": ["키워드1 (Broad)", "키워드2 (Specific A)", "키워드3 (Specific B)"],
          "targetCategoryName": "위 목록 중 하나 (정확히)",
          "minPrice": 30000,
          "maxPrice": 40000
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

      Integer minPrice = root.has("minPrice") && !root.get("minPrice").isNull() ? root.get("minPrice").asInt() : null;
      Integer maxPrice = root.has("maxPrice") && !root.get("maxPrice").isNull() ? root.get("maxPrice").asInt() : null;

      if (categoryIds.isEmpty()) {
        log.warn("⚠️ [Ali AI] 카테고리 미매칭 ('{}') -> 전체 검색", categoryName);
      } else {
        log.info("🎯 [Ali AI] 전략 수립: '{}' + Keywords {} (Price: {}~{}) -> ID {}개 타겟팅",
            categoryName, keywords, minPrice, maxPrice, categoryIds.size());
      }

      // [Mapping] Convert to KeywordPairs for Adapter
      List<SearchIntent.KeywordPair> pairs = keywords.stream()
          .map(k -> new SearchIntent.KeywordPair(k, null))
          .collect(java.util.stream.Collectors.toList());

      return new SearchIntent(
          keywords, keywords.get(0), null,
          pairs, // Dual Keywords Passed Here
          "LAST_VOLUME_DESC", minPrice, maxPrice, null,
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

        ### 🛑 검수 기준 (Strict Curation)
        1. **사용자 의도**: "%s"
        2. **필터링 대상 (가차없이 제거)**:
           - **원재료/부자재 제거**: "김치전"을 찾을 때 '식용유', '부침가루', '프라이팬' 등은 **제거**하세요. 오직 '완제품(밀키트/냉동)'만 남기세요.
           - **대용량/업소용 제거**: 사용자가 "혼자", "간편" 등을 언급했다면, '10kg', '대량', '업소용' 제품은 **제거**하세요.
           - **인간용 vs 반려동물용**: 반려동물 장난감을 찾는데, **사람용 도구(진짜 낚시대, 공구)**가 나오면 즉시 제거하세요.
           - **상황 부적합**: "비행기"용에 "차량용" 제품 X.
           - **단순 연관성 제거**: "A를 만들기 위한 B"는 오답입니다. **"A 그 자체"**만 정답입니다.
           - *기준*: "이걸 배고픈 사용자가 당장 뜯어서 먹거나 쓸 수 있는가?" -> No면 제거.
        3. **목표**: 적당히 관련 있는 50개를 주는 것보다, **완벽하게 들어맞는 10개**를 주는 것이 훨씬 낫습니다. 의심스러우면 과감히 버리세요.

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

    String jsonResponse = callGeminiText(prompt, true, 0.4f, "컨셉별 통합 대본 생성"); // Temperature slightly increased for
                                                                              // creativity within constraints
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

    // [Prompt Enhancement] 단순 묘사가 아닌 쇼츠 제작용 메타데이터 추출 요청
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
      com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(processor.extractJsonObject(jsonText));

      String desc = root.path("description").asText("설명 없음");
      String mood = root.path("mood").asText("-");
      String hook = root.path("marketingHook").asText("-");
      String overlay = root.path("overlayText").asText("");

      // [String Format Strategy]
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
    if (response == null || response.getCandidates() == null || response.getCandidates().isEmpty()) {
      return "";
    }
    return response.getCandidates().get(0).getContent().getParts().get(0).getText();
  }
}
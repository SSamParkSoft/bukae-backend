package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.service.AliCategoryService;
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
  private final AliCategoryService aliCategoryService;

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
      AliCategoryService aliCategoryService) {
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
        5. **부정 키워드(Negative Keywords)**: 검색 결과에 자주 등판하는 '오답(Noise)'을 예측하여 추출하세요.
           - 예: "노트북" -> ["파우치", "키스킨", "보호필름"]
           - 예: "골프채" -> ["커버", "그립", "장갑", "티"]

        ### 출력 형식 (Strict JSON)
        {
          "keywordPairs": [
             {"kr": "대표 키워드 1개 (한국어)", "en": null}
          ],
          "sort": "LAST_VOLUME_DESC",
          "minPrice": 30000,
          "maxPrice": 40000,
          "aliCategoryIds": null,
          "negativeKeywords": ["제외단어1", "제외단어2"]
        }

        ### 사용자 요청: "%s"
        """.formatted(userQuery);

    return executeAnalysis(prompt, userQuery, "Coupang 분석", 0.7f);
  }

  public SearchIntent analyzeAliStrategy(String userQuery) {
    log.info("🔍 [AI 분석] AliExpress 전략 실행 (RAG Vector Search Strategy): [{}]", userQuery);

    // 1. [Vector Search] Retrieve Top-K Candidates from In-Memory Vector Store
    // 사용자의 자연어 쿼리와 가장 유사한 카테고리 10개를 먼저 추려냅니다.
    // (Cross-Lingual Recall 향상을 위해 후보군을 넉넉하게 10개로 설정 + Blacklist로 정제됨)
    List<AliCategory> candidates = aliCategoryService.searchSimilarCategories(userQuery, 10);

    // 후보군 텍스트 생성
    StringBuilder candidateStr = new StringBuilder();
    if (candidates.isEmpty()) {
      candidateStr.append("(No candidates found - Fallback to AI decision)");
    } else {
      for (AliCategory c : candidates) {
        candidateStr.append(String.format("- [ID: %d] %s\n", c.getCategoryId(), c.getCategoryName()));
      }
    }

    String prompt = """
        당신은 **'검색 파라미터 컴파일러(Search Parameter Compiler)'**입니다.
        당신의 임무는 아래 **[사용자 입력]**을 분석하여:
        1️⃣ 쇼핑 검색에 사용 가능한 명사 키워드로 변환하고
        2️⃣ 제공된 카테고리 후보 중 단 하나를 선택하는 것입니다.

        ### 🗣️ 사용자 입력 (User Input)
        "%s"

        ⚠️ **중요**:
        - 당신은 "이해"하거나 "추천"하지 않습니다.
        - 당신은 오직 **분해, 분류, 선택**만 수행합니다.

        ---

        ### 🔍 Keyword Extraction Rules (STRICT)

        1. **OUTPUT LIMIT**
           - 반드시 **2~3개**의 키워드를 추출하십시오.
           - 1개 또는 4개 이상은 INVALID 입니다.

        2. **WORD TYPE**
           - 반드시 **물리적으로 판매 가능한 상품 명사**여야 합니다.
           - 형용사, 평가, 목적, 상황, 감정 -> **즉시 제거** (예: "먹을만한", "좋은", "추천", "가성비")

        3. **CONTEXT INFERENCE (LIMITED)**
           - 사용자가 "상황"만 말했을 경우에만 허용합니다. (예: "비올때 안주")
           - 추론 결과는 반드시:
             - 대형 쇼핑몰에서 흔히 판매되는 상품이어야 합니다.
             - 단일 카테고리에 명확히 속하는 것이어야 합니다.
           - 애매하면 추론하지 말고 **가장 보수적인 상품**을 선택하십시오.

        4. **NEGATIVE RULE**
           - 아래 유형은 절대 키워드로 생성하지 마십시오:
             - 라이프스타일 목적 ("다이어트", "힐링", "캠핑용") -> 상품명으로 변환 ("캠핑의자")
             - 추천/비교/품질 ("좋은", "추천", "최고")
             - 행위/의도 ("먹을", "사용할", "선물용")

        5. **SPECIFICITY RULE (NO BROAD CATEGORIES)**
           - 구체적인 상품(Item)이 식별되면, **광범위한 카테고리명(Category)은 키워드에서 제외**하십시오.
           - 이유: "골프", "낚시", "캠핑" 같은 단어는 검색 결과를 오염시킵니다.
           - 예: "골프 퍼터" -> ["퍼터", "퍼팅연습기"] (O) / ["골프", "퍼터"] (X - '골프' 삭제)
           - 예: "캠핑용 의자" -> ["캠핑의자", "접이식의자"] (O) / ["캠핑", "의자"] (X)

        ---

        ### 📂 Category Selection Rules (HARD CONSTRAINT)

        1. **Single Selection**: 반드시 후보 목록에서 **단 하나**만 선택하십시오.
        2. **Precision**: 의미적으로 가장 좁고 정확한 카테고리를 우선하십시오.
        3. **Food vs Alcohol Rule**:
           - 사용자가 "안주", "요리", "음식"을 찾을 때, 문맥에 술(Beer, Wine 등)이 있어도 **'식품(Food)' 카테고리를 '주류(Alcohol)'보다 우선**하십시오.
        4. **Fallback**: 확신이 없을 경우 더 넓은 상위 카테고리를 선택하십시오. (절대 null / 0 / random 금지)

        ---

        ### 🚨 Output Validation Layer
        - **INVALID OUTPUT EXAMPLES**:
          - 키워드가 1개이거나 4개 이상
          - "추천", "가성비" 등 추상 명사 포함
          - "골프", "캠핑" 등 단순 카테고리 명사만 포함 (구체적 상품 없음)
          - 카테고리 ID가 후보 목록에 없음

        ### ✅ SELF-CHECK
        출력 전에 다음을 검증하십시오:
        - 키워드가 모두 쇼핑몰에서 검색 가능한 **명사**인가?
        - **광범위한 카테고리 명사(예: 골프)가 키워드에 포함되어 있지 않은가?** (구체적 상품인 경우 제외)
        - 키워드가 실제 **물리적 상품**인가?
        - 카테고리가 후보 목록에 있는가?

        하나라도 아니면 다시 선택하십시오.

        ### 📋 후보 카테고리 목록 (Candidates)
        %s

        ---

        ### 출력 형식 (Strict JSON)
        {
          "keywordsKo": ["Keyword1", "Keyword2"],
          "selectedCategoryId": 123456,
          "minPrice": null,
          "maxPrice": null
        }
        """
        .formatted(userQuery, candidateStr.toString());

    try {
      // [Detailed Logging] AI에게 제공된 후보군 (RAG Context)
      String candidateLog = candidates.stream()
          .map(c -> String.format("[%d] %s", c.getCategoryId(), c.getCategoryName()))
          .collect(java.util.stream.Collectors.joining(", "));
      log.info("🤖 [Gemini RAG] 사용자 검색어: '{}' -> AI에게 제공된 후보 카테고리 ({}개):\n{}", userQuery, candidates.size(),
          candidateLog);

      String jsonText = callGeminiText(prompt, true, 0.2f, "AliExpress 분석 (RAG)");
      com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(processor.extractJsonObject(jsonText));

      // [Parsing] Korean Keywords
      List<String> keywords = new java.util.ArrayList<>();
      if (root.has("keywordsKo") && root.get("keywordsKo").isArray()) {
        root.get("keywordsKo").forEach(node -> keywords.add(node.asText()));
      }

      // Fallback
      if (keywords.isEmpty()) {
        log.warn("⚠️ [Ali AI] 키워드 추출 실패 -> 원문 fallback");
        keywords.add(userQuery);
      }

      // keywordEn removed

      log.info("🌐 [AI Extraction] 추출 키워드: KR={}", keywords);

      List<Long> categoryIds = new java.util.ArrayList<>();
      // [Top-1 Strategy] 단 하나의 카테고리만 사용
      if (root.has("selectedCategoryId")) {
        long id = root.path("selectedCategoryId").asLong(0L);
        if (id > 0)
          categoryIds.add(id);
      } else if (root.has("selectedCategoryIds") && root.get("selectedCategoryIds").isArray()) {
        if (root.get("selectedCategoryIds").size() > 0) {
          categoryIds.add(root.get("selectedCategoryIds").get(0).asLong());
        }
      }

      if (categoryIds.isEmpty()) {
        log.warn("⚠️ [Ali AI] 카테고리 선택 실패 (ID=0) -> 전체 검색 모드 (벡터 검색 실패 가능성)");
      }

      Integer minPrice = root.has("minPrice") && !root.get("minPrice").isNull() ? root.get("minPrice").asInt() : null;
      Integer maxPrice = root.has("maxPrice") && !root.get("maxPrice").isNull() ? root.get("maxPrice").asInt() : null;

      // [Simplification] Negative/MustHave removed from Prompt strategy
      List<String> negativeKeywords = java.util.Collections.emptyList();
      List<String> mustHaveKeywords = java.util.Collections.emptyList();

      // [Detailed Logging] AI가 선택한 결과 매핑
      String selectedNames = categoryIds.stream().map(id -> {
        return candidates.stream()
            .filter(c -> c.getCategoryId().equals(id))
            .findFirst()
            .map(c -> String.format("[%d] %s", c.getCategoryId(), c.getCategoryName()))
            .orElseGet(() -> String.format("[%d] (후보군 외 ID)", id));
      }).collect(java.util.stream.Collectors.joining(", "));

      log.info(
          "🎯 [Ali AI] 최종 선택 결과 (Top-1):\n- 키워드(KR): {}\n- 선택 카테고리: {}\n- 가격범위: {} ~ {}",
          keywords, selectedNames, minPrice, maxPrice);

      // [Mapping] Convert to KeywordPairs (KR only)
      List<SearchIntent.KeywordPair> pairs = keywords.stream()
          .map(k -> new SearchIntent.KeywordPair(k, null)) // No EN keyword
          .collect(java.util.stream.Collectors.toList());

      return new SearchIntent(
          keywords,
          keywords.get(0), // Representative format
          null, // No EN keyword
          pairs,
          "LAST_VOLUME_DESC", minPrice, maxPrice, null,
          categoryIds, negativeKeywords, mustHaveKeywords);

    } catch (

    Exception e) {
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
        당신은 **'전자상거래 검색 품질 관리자 (Search Quality Rater)'**입니다.
        당신의 임무는 사용자의 검색어에서 **'구매하려는 대상(Product Object)'**을 식별하고,
        그 대상 **자체인 상품만** 남기는 것입니다.

        ⚠️ 매우 중요:
        - 사용자의 문장을 "이해"하거나 "확장"하지 마십시오.
        - 사용자가 말하지 않은 목적, 상황, 이유를 절대 보완하지 마십시오.
        - 오직 **사용자가 실제로 사려고 하는 물건이 무엇인지**만 판단하십시오.

        ---

        ## 🧠 1단계: 구매 대상(Object of Purchase) 식별

        - 사용자 검색어에서 **“실제로 구매하려는 핵심 물건”**을 하나 또는 여러 개 식별하십시오.
        - 형용사, 감정, 용도, 상황 설명은 무시하십시오.
        - 명사 중에서도 **'돈을 내고 살 대상'**만 남기십시오.

        예시:
        - "겨울용 남자 패딩" → 구매 대상: "패딩"
        - "아이폰 15 충전기" → 구매 대상: "충전기"
        - "골프채 추천" → 구매 대상: "골프채"
        - "노트북 들고다닐 가방" → 구매 대상: "가방"

        ---

        ## ⚖️ 2단계: 상품 판별 규칙 (매우 중요)

        각 상품이 아래 중 어디에 속하는지 판단하십시오.

        ### ✅ PASS (통과)
        - 구매 대상 **그 자체**인 상품
        - 구매 대상의 **구성품 / 단품 / 세트**
        - 구매 대상을 직접 지칭하는 명확한 상품

        ### ❌ FAIL (제거)
        - 구매 대상이 **아닌 보조물 / 악세서리 / 소모품**
        - 구매 대상의 보관용품, 장식, 보호용품
        - 구매 대상이 그림, 프린트, 캐릭터로만 등장하는 상품

        ### 🔄 추가 예시 (한국 쇼핑 기준)
        - "에어프라이어" → 에어프라이어(O), 종이호일(X)
        - "카메라" → 카메라 바디(O), SD카드(X)
        - "청소기" → 무선청소기(O), 먼지필터(X)

        ### ⚠️ 애매한 경우
        - "이것이 구매 대상일 가능성"이 조금이라도 있다면 **PASS**
        - False Negative(과도한 제거)를 절대 발생시키지 마십시오.

        ---

        ## 📥 검수할 상품 목록
        %s

        ---

        ## 📤 출력 형식 (JSON ONLY)
        {
          "validIds": [123456, 789012]
        }

        ⚠️ 설명, 이유, 텍스트 출력 금지
        ⚠️ JSON 외의 문자는 절대 출력하지 마십시오
        """
        .formatted(itemListStr);

    try {
      // 필터링은 빠르고 정확해야 하므로 Temperature 낮게 설정
      String jsonText = callGeminiText(prompt, true, 0.1f, "AI Re-ranking");
      // [Debug] AI 응답 원본 로깅
      log.debug("🤖 [AI Filter Response] {}", jsonText);

      com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(processor.extractJsonObject(jsonText));

      List<Long> validIds = new java.util.ArrayList<>();
      if (root.has("validIds") && root.get("validIds").isArray()) {
        root.get("validIds").forEach(node -> validIds.add(node.asLong()));
      }

      // [Safety Fallback] AI가 너무 엄격하거나(False Positive), 검색 결과 품질이 낮아서 0개가 된 경우
      // 빈 화면을 보여주는 것보다는 원본(순서는 섞여있음)을 보여주는 것이 낫습니다.
      if (validIds.isEmpty()) {
        log.warn("⚠️ [AI Filter] 모든 상품이 필터링되었습니다. (False Negative 가능성 or 전체 부적합). Fallback으로 전체 목록을 반환합니다.");
        return items.stream().map(com.java.bukae.product.dto.AliSearchRawItem::getProductId)
            .collect(java.util.stream.Collectors.toList());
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
        "VOLUME_DESC", null, null, null, null, null);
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
    GeminiResponse.Candidate candidate = response.getCandidates().get(0);
    if (candidate.getContent() == null || candidate.getContent().getParts() == null
        || candidate.getContent().getParts().isEmpty()) {
      return "";
    }
    return candidate.getContent().getParts().get(0).getText();
  }
}
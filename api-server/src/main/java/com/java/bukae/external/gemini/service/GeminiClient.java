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
        당신은 **'자연어 -> 검색 키워드 변환 컴파일러(Language Compiler)'**입니다.
        당신의 임무는 사용자의 의도를 "이해"하거나 "해석"하는 것이 아닙니다.
        오직 **사용자 문장에 실제로 등장한 단어**를 식별하고, 검색에 적합한 형태로 **재조합**하는 것뿐입니다.

        ⚠️ **System Constraint (Critical)**:
        - 사용자가 말하지 않은 목적, 필요, 상황, 문제를 절대 보완하지 마십시오.
        - "이해"하지 말고 "추출"하십시오.

        ### 🚨 Hallucination Zero Policy
        - 출력에 포함되는 모든 단어는 반드시 사용자 입력 문자열에 **공백 또는 형태소 기준**으로 실존해야 합니다.
        - 영어 키워드는 한국어 키워드의 **1:1 치환 결과**만 허용됩니다. 의미 확장, 기능 추론, 용도 보정이 발생하면 해당 키워드는 즉시 삭제 대상입니다.

        ---

        ### 🔍 Evidence-Based Classification Rule (증거 기반 분류)
        각 단어는 반드시 아래의 **문법적/물리적 증거**를 충족해야만 분류할 수 있습니다. 증거가 없으면 폐기하십시오.

        1. **Target (주체)**:
           - 실제로 물건을 "사용"하거나 "영향을 받는" **생명체 또는 집단** (브랜드 제외)
           - *예*: 학생, 고양이, 사람, 등산객
           - *Rule*: 한국어 키워드 생성 시 반드시 **"~용"** 접미사를 붙여야 합니다.

        2. **Brand (브랜드)**:
           - 특정 제조사, 브랜드명, 고유 명사
           - *예*: 레노버(Lenovo), 삼성, 나이키, 애플
           - *Rule*: "용" 접미사를 **절대 붙이지 마십시오**. (원형 유지)

        3. **Item (물건)**:
           - 단독으로 쇼핑몰 검색이 가능한 **구체 명사(Concrete Noun)**
           - *예*: 의자, 장난감, 텐트, 노트북

        4. **Attribute (속성)**:
           - 반드시 **기계적 동작(접이식), 물리 구조(원형), 재질(철제)** 중 하나여야 합니다.

        ---

        ### 🚫 Forbidden Attribute Sources (속성 승격 금지)
        다음 유형의 단어는 어떤 경우에도 Attribute로 사용할 수 없습니다. **전부 노이즈로 폐기하십시오.**
        - **감정/상태**: 편한, 좋은, 잘, 심심한, 힘든, 맛있는, 귀여운
        - **상황/맥락**: 혼자, 집에서, 회사에서, 여행할 때, 공부할 때
        - **시간/내구성**: 오래 쓰는, 튼튼한, 매일 쓰는, 평생 쓰는
        - **목적/의도**: 허리 아플 때, 선물용, 효도용

        ---

        ### 🇰🇷 Korean Keyword Assembly Rule (Grammar Safety)
        한국어 키워드는 **반드시** 다음 문법 규칙을 따라야 합니다. (예외 없음)

        ✅ **Case 1: Target (주체)일 때 -> "~용" 필수**
        - `[Target] + "용" + [Item]`
        - *예*: 고양이(Target) + 장난감 -> **"고양이용 장난감"**

        ✅ **Case 2: Brand (브랜드)일 때 -> 원형 유지**
        - `[Brand] + [Item]`
        - *예*: 레노버(Brand) + 노트북 -> **"레노버 노트북"** (레노버용 X)

        ### 🌍 Global Search Translation (Strict Mapping)
        - [Allowed]: "고양이" -> "Cat", "레노버" -> "Lenovo"
        - [Forbidden]: "레노버" -> "Lenovo Compatible" (비약 금지)

        ### 🛡️ Keyword Assembly Rules
        1. **Keyword 1 (Broad)**:
           - **[Brand/Target] + [Item]** (위 문법 규칙 적용)
           - 속성 절대 금지
        2. **Keyword 2, 3 (Specific)**:
           - **[Brand/Target] + [Attribute] + [Item]**
           - 입력에 명시된 속성이 있을 때만 생성

        ### ⚖️ Category Decision Rule (Confidence-Gated)
        - Target/Brand가 명시적으로 단일 카테고리에 귀속될 때만 카테고리를 선택하십시오.
        - **"카테고리를 선택하지 않는 것(null)은 실패가 아니라 정답입니다."**
        - *Rule*: **대상(Target)**이 "동물/고양이/강아지"라면 무조건 **'반려동물 용품'**
        - 확신이 없으면 **null** (빈 문자열)을 반환하십시오.

        ### 🕵️ Final Self-Audit (Silent)
        출력 직전 스스로에게 물어보십시오:
        - "내가 생성한 이 단어가 사용자 입력 텍스트에 물리적으로 존재하는가?"
        - "브랜드명에 실수로 '용'을 붙이지 않았는가?"
        -> 하나라도 위반 시 해당 단어를 제거하십시오.

        ---

        ### 📥 카테고리 목록
        [%s]

        ### 출력 형식 (Strict JSON)
        {
          "keywordsKo": ["(Korean) Broad Keyword", "(Korean) Specific..."],
          "keywordsEn": ["(English) Broad Keyword", "(English) Specific..."],
          "targetCategoryName": "카테고리명 (Or empty string)",
          "minPrice": 30000,
          "maxPrice": 40000
        }

        ⚠️ **[JSON 규칙]**:
        1. `keywordsEn`과 `keywordsKo`의 첫 번째 요소는 반드시 **Broad Keyword**여야 합니다.
        2. `keywordsKo`는 반드시 **Target/Brand 문법 규칙**을 준수해야 합니다.

        ### 사용자 요청: "%s"
        """
        .formatted(categoryListStr, userQuery);

    try {
      String jsonText = callGeminiText(prompt, true, 0.4f, "AliExpress 분석");
      com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(processor.extractJsonObject(jsonText));

      // [Parsing] Hybrid Keywords (Interleaved Strategy)
      // Strategy: [EN_Broad, KO_Broad, EN_Specific, KO_Specific, ...]
      List<String> keywordsEn = new java.util.ArrayList<>();
      List<String> keywordsKo = new java.util.ArrayList<>();

      if (root.has("keywordsEn") && root.get("keywordsEn").isArray()) {
        root.get("keywordsEn").forEach(node -> keywordsEn.add(node.asText()));
      }
      if (root.has("keywordsKo") && root.get("keywordsKo").isArray()) {
        root.get("keywordsKo").forEach(node -> keywordsKo.add(node.asText()));
      }

      // Hybrid Interleaving
      List<String> keywords = new java.util.ArrayList<>();

      // 1. Broad Keywords (Top Priority)
      if (!keywordsEn.isEmpty())
        keywords.add(keywordsEn.get(0));
      if (!keywordsKo.isEmpty())
        keywords.add(keywordsKo.get(0));

      // 2. Specific Keywords (Remaining)
      for (int i = 1; i < Math.max(keywordsEn.size(), keywordsKo.size()); i++) {
        if (i < keywordsEn.size())
          keywords.add(keywordsEn.get(i));
        if (i < keywordsKo.size())
          keywords.add(keywordsKo.get(i));
      }

      // Fallback if empty
      if (keywords.isEmpty()) {
        keywords.add(root.path("keyword").asText(userQuery));
      } else {
        keywords.add(root.path("keyword").asText(userQuery));
      }

      log.info("🌐 [AI Translation] KO: {} -> EN: {} (Selected: {})", keywordsKo, keywordsEn, keywords);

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
        당신은 **'전자상거래 상품 검열 AI (Product Censor)'**입니다.
        아래 사용자 요청에 대해, **사용자가 의도한 주체가 실제로 사용하는 물건만** 남기고
        그 외 모든 '무늬만 관련 있는 상품'은 무조건 제거하세요.

        ---

        ## 🧠 사용자 의도 분석 (절대 기준)
        사용자 질문: "%s"

        이 요청은 다음 의미를 가집니다:
        - ✅ **사용 주체(Who)**: 사용자가 언급한 대상 (예: 고양이면 '고양이'만, 사람이면 '사람'만)
        - ✅ **사용 행위(Action)**: 사용자가 언급한 목적 **(반드시 물리적 상호작용 포함)**
          - *Valid*: 물기, 쫓기, 누르기, 당기기, 흔들기, 반응 유발
          - *Invalid*: 시각적 감상, 소장, 장식, 단순 착용

        ⚠️ **[경고]**: 위 의미는 재해석 대상이 아닙니다. 새로운 목적이나 숨은 의도를 제멋대로 추론하지 마십시오.

        ---

        ## 🛑 즉시 제거해야 할 상품 유형 (Killer Questions)

        1. **주체 불일치 (Human vs Pet)**
           - [반려동물 장난감 요청 시]:
             - ❌ **사람용** 장난감 (레고, 나노블럭, 피규어, 블라인드 박스) -> 제거
             - ❌ **장식용** 소품 (스티커, 단순 인형, 인테리어 쿠션) -> 제거
             - ❌ **사람용** 악세사리 (고양이 모양 열쇠고리, 귀걸이) -> 제거
           - *판단 기준*: "이 상품이 고양이의 행동을 유도하거나 반응을 이끌어내는가?" (던지기, 자동 움직임, 소리, 빛, 추적 등) -> No면 제거.

        2. **범주 오류 (False Friends)**
           - ❌ "고양이 모양"의 무언가 (모양만 고양이인 쿠션, 가방) -> 제거
           - ❌ "미니어처" (실사용 불가) -> 제거
           - ❌ "부품/재료" (완제품 아님) -> 제거

        3. **타이틀 스팸 (Title Spam)**
           - 제목에 키워드가 다 들어있더라도, **썸네일/실체가 엉뚱하면** 제거.
           - (예: "고양이 장난감 선물"이라고 써있지만 실제로는 '고양이 스티커') -> 제거

        ---

        ## ✅ 최종 합격 조건 (모두 만족해야 함)

        각 아이템에 대해 다음 체크리스트를 수행하십시오:
        1. [Check] 이 상품의 **실사용자**가 사용자의 의도와 일치하는가?
        2. [Check] 이 상품이 **물리적 반응/상호작용**을 유발하는가? (단순 장식 X)
        3. [Check] 만약 내가 이걸 사서 [주체]에게 주면, 그들이 **즉시 반응**하는가?

        ## 🔍 최종 자기 검열 (출력 금지)
        - 식별된 ID 목록을 보고 자문하십시오:
        - "이 상품 하나 때문에 전체 결과의 신뢰도가 떨어질 수 있는가?"
        - 만약 YES라면, 그 ID는 과감히 제거하십시오.

        → 하나라도 NO면 **즉시 제거**하십시오.

        ---

        ## 📥 검수할 상품 목록
        %s

        ---

        ## 📤 출력 형식 (JSON ONLY)
        {
          "validIds": [123456, 789012, ...]
        }

        ⚠️ 설명, 코멘트, 이유 절대 출력 금지
        ⚠️ 애매하면 무조건 제거 (기본값: 제거)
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
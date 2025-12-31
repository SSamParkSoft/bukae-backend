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

        ### 핵심 전략:
        1. **키워드 (keywords)**:
           - 한국 쇼핑몰용 '한글 키워드'와 글로벌용 '영문 키워드(선택)'를 혼합하여 가장 정확도 높은 1개의 복합 명사를 생성하세요.
           - 예: "가성비 좋은 독거미 키보드" -> "AULA F87 기계식 키보드" (브랜드+모델명+카테고리 조합)
           - 예: "여름에 입기 좋은 시원한 반팔" -> "여성 린넨 반팔 티셔츠" (소재+대상+카테고리)
           - **동음이의어 및 기계/부품 오검색 방지 (중요)**:
             - 알리익스프레스는 단일 명사 검색 시 **관련 기계(Machine)나 부품**을 먼저 보여주는 경향이 있습니다. 반드시 **'형용사+명사'** 또는 **'복합 명사'**를 사용하세요.

             - **(Case A: 기계/도구 충돌)**: 식품명만 쓰면 제조기가 나옵니다.
               - "육포" -> "소고기 육포", "건조 육포" (그냥 육포라고 하면 건조기가 나옴)
               - "팝콘" -> "카라멜 팝콘", "전자레인지 팝콘" (그냥 팝콘이라고 하면 펜/기계가 나옴)
               - "소세지" -> "핫바 소세지", "비엔나 소세지" (그냥 소세지라고 하면 케이싱/기계가 나옴)

             - **(Case B: 동음이의어/모델명 충돌)**:
               - "김" -> "맛김", "구운 김", "조미김" ('김' 한 글자는 'Steam(김)'이나 'Kim(성씨)'로 인식됨)
               - "나초" -> "나초 과자", "나초 치즈 칩" (그냥 나초라고 하면 '갤럭시 A12 나초' 부품이 나옴)
               - "마우스" -> "컴퓨터 마우스" (인형이나 동물이 아님)


           - **[중요] '대상/상황' 중심 키워드 절대 금지 (검색 품질 치명적)**:
             - 알리익스프레스는 상품명(Noun) 매칭이 핵심입니다. 대상("20대", "여친")이나 상황("생일", "캠핑", "집들이")을 키워드에 포함하면 **해당 단어가 들어간 엉뚱한 카테고리(장비, 포장지 등)**가 검색됩니다.
             - **반드시 '상황' 수식어를 제거하고, 그 상황에서 쓰이는 '구체적 사물 이름'만 남기세요.**

             - **(Case 1: 식품/간식)**: "캠핑 간식", "불멍 간식" -> '캠핑' 단어 절대 금지.
               - (Bad): "캠핑 간식", "불멍 쫀드기" (X -> 캠핑 버너, 장작이 검색됨)
               - (Good): "마시멜로우", "쥐포", "육포", "고구마", "소세지", "컵라면", "팝콘" (O)

             - **(Case 2: 선물/추천)**: "20대 여자 생일선물" -> '20대', '선물' 단어 절대 금지.
               - (Bad): "20대 선물", "친구 생일 선물" (X)
               - (Good): "무드등", "바디미스트", "파자마", "블루투스 스피커", "디지털 액자" (O)

             - 예: "자취방 꿀템" -> ["미니 가습기", "규조토 발매트", "암막 커튼", "무드등", "멀티탭 정리함", "스팀 다리미", "논슬립 옷걸이", "라탄 바구니", "극세사 이불", "실내화"]

           - 불용어 제거: "추천해줘", "얼마야", "찾아줘", "인기순", "보여줘" 등은 절대 포함하지 마세요.

        2. **가격 (price) 및 정렬**:
           - "5만원 이하", "30달러 미만" 등의 표현을 정확히 파싱하여 정수(KRW 기준)로 변환하세요.
           - "**3만원대**" 같은 표현은 `minPrice: 30000`, `maxPrice: 40000` 처럼 범위를 설정하세요.
           - **정렬 전략 변경**: 알리익스프레스 특성상 최저가 정렬은 품질이 낮은 미끼 상품이 많습니다.
             - "가성비", "추천", "인기" 등 대부분의 경우 무조건 **sort="LAST_VOLUME_DESC"**(판매량순)을 사용하세요.
             - 오직 사용자가 "제일 싼거", "최저가", "가격 낮은순"이라고 **명시적으로 요구한 경우에만** "SALE_PRICE_ASC"를 사용하세요.
           - "비싼거", "고급" -> minPrice를 높게 책정하고 sort="LAST_VOLUME_DESC" 유지.

        ### 사용자 요청: "%s"

        ### 출력 형식 (Strict JSON):
        {
          "keywords": ["브랜드+모델명 핵심키워드"],
          "sort": "LAST_VOLUME_DESC",  // LAST_VOLUME_DESC(기본) 또는 SALE_PRICE_ASC
          "minPrice": null,       // 없으면 null
          "maxPrice": null,       // 없으면 null
          "pageSize": 20
        }
        """
        .formatted(userQuery);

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
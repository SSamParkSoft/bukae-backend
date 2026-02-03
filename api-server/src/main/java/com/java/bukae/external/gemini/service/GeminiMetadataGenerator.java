package com.java.bukae.external.gemini.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.GeminiConfig;
import com.java.bukae.external.gemini.dto.GeminiRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * <h2>Gemini 메타데이터 생성기</h2>
 * <p>
 * 유튜브/SNS 영상 업로드에 필요한 제목, 상세 설명, 해시태그 등을 생성합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GeminiMetadataGenerator {

    private final GeminiProcessor processor;
    private final ObjectMapper objectMapper;
    private final GeminiConfig geminiConfig;

    private static final float TEMP_CREATIVE = 0.8f;
    private static final float TEMP_BALANCED = 0.5f;

    /**
     * <b>[영상 제목 생성]</b>
     * <p>
     * "100만 유튜버 썸네일 전략가" 페르소나를 활용하여 클릭률(CTR) 높은 제목을 생성합니다.
     * </p>
     */
    public String generateVideoTitle(String desc, String script) {
        String inputJson = safeSerialize(Map.of(
                "productInfo", desc,
                "scriptContent", script));

        String prompt = """
                당신은 100만 유튜버의 썸네일 전략가입니다. 클릭률(CTR)을 폭발시킬 수 있는 제목을 작성하세요.
                - 목표: 호기심 유도, 이득 강조, 짧고 강렬함.
                - 규칙: 20자 이내, 이모지 1개 포함, 제목 텍스트만 출력.
                - 컨텍스트 (JSON): %s
                """.formatted(inputJson);

        return callGeminiText(prompt, false, TEMP_CREATIVE, "영상 제목 생성");
    }

    /**
     * <b>[영상 상세 설명 생성]</b>
     * <p>
     * SNS 알고리즘에 최적화된 상세 설명 텍스트를 생성합니다.
     * 가독성을 위해 마크다운을 배제하고 이모지와 개행을 적극 활용합니다.
     * </p>
     */
    public String generateVideoDescription(String desc, String script) {
        String inputJson = safeSerialize(Map.of(
                "productInfo", desc,
                "scriptContent", script));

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

                ### 데이터 (JSON):
                %s

                ### 출력 형식:
                사설 없이 개행과 텍스트, 이모지만으로 구성된 본문만 출력하세요.
                """.formatted(inputJson);

        return callGeminiText(prompt, false, TEMP_CREATIVE, "상세 설명 생성");
    }

    /**
     * <b>[해시태그 생성]</b>
     * <p>
     * 노출 범위를 극대화할 수 있는 전략적 키워드를 조합하여 해시태그 리스트를 생성합니다.
     * </p>
     */
    public String generateVideoHashtags(String desc, String script) {
        String inputJson = safeSerialize(Map.of(
                "productInfo", desc,
                "scriptContent", script));

        String prompt = """
                당신은 소셜 미디어 알고리즘 전문가입니다. 노출 범위를 극대화할 해시태그 10-12개를 추출하세요.
                - 전략: 메가 키워드 30%%, 타겟 키워드 50%%, 바이럴 키워드 20%% 조합.
                - 규칙: '#' 포함, 공백 구분, 사설 없이 해시태그 리스트만 출력.
                - 데이터 (JSON): %s
                """.formatted(inputJson);

        return callGeminiText(prompt, false, TEMP_BALANCED, "해시태그 생성");
    }

    private String callGeminiText(String prompt, boolean isJson, float temp, String task) {
        GeminiRequest requestBody = GeminiRequest.builder()
                .contents(List.of(
                        GeminiRequest.Content.builder()
                                .parts(List.of(GeminiRequest.Part.fromText(prompt)))
                                .build()))
                .generationConfig(GeminiRequest.GenerationConfig.builder()
                        .temperature(temp).maxOutputTokens(8192)
                        .responseMimeType(isJson ? "application/json" : null).build())
                .safetySettings(GeminiConfig.DEFAULT_SAFETY_SETTINGS)
                .build();

        return processor.extractTextFromResponse(processor.sendRequest(requestBody, geminiConfig.getApi().getKey(),
                geminiConfig.getGenerateContentUrl(), task)).trim();
    }

    private String safeSerialize(Object object) {
        try {
            return objectMapper.writeValueAsString(object);
        } catch (Exception e) {
            log.warn("⚠️ JSON 직렬화 실패: {}", e.getMessage());
            return String.valueOf(object);
        }
    }
}

package com.java.bukae.image.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

import java.util.Arrays;

@Getter
public enum ShortsScriptType {

    HIGH_TENSION("ENTERTAINMENT", "하이텐션 예능형",
            "말투: '대박', '미쳤음' 같은 유행어를 쓰고 호들갑을 떨어라. 텐션이 높고 말이 빨라야 함. (반말)",
            "와 대박! 이거 아직도 모르는 사람 있어?"),

    EXPERT_FACTS("INFORMATION", "팩트 폭격기형",
            "말투: 전문가스럽고 냉철하게 분석해라. '결론부터 말합니다' 같은 표현 사용. (존댓말)",
            "아직도 이걸 그냥 쓰시나요? 결론부터 말씀드립니다."),

    FRIENDLY_NEIGHBOR("EMPATHY", "옆집 친구형",
            "말투: 친한 친구에게 말하듯이 편안하게. '있잖아', '~하더라' 사용. (친근한 반말)",
            "있잖아, 나 요즘 이것 때문에 진짜 고민 많았거든?"),

    EMOTIONAL_VIBE("HEALING", "감성 나레이션형",
            "말투: 차분하고 시적인 표현. 부드럽고 따뜻한 어조. (부드러운 존댓말)",
            "오늘 하루, 당신의 마음은 어떠셨나요?");

    private final String code;
    private final String title;
    private final String promptInstruction; // AI 스타일 가이드
    private final String openingPhrase;     // 오프닝 고정 멘트 (추가됨)

    ShortsScriptType(String code, String title, String promptInstruction, String openingPhrase) {
        this.code = code;
        this.title = title;
        this.promptInstruction = promptInstruction;
        this.openingPhrase = openingPhrase;
    }

    @JsonValue
    public String getCode() {
        return code;
    }

    @JsonCreator
    public static ShortsScriptType from(String value) {
        return Arrays.stream(ShortsScriptType.values())
                .filter(type -> type.getCode().equalsIgnoreCase(value))
                .findFirst()
                .orElse(null);
    }
}
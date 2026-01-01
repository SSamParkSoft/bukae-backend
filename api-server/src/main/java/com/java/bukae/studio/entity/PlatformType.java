package com.java.bukae.studio.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.stream.Stream;

/**
 * [플랫폼 타입]
 * <p>
 * 영상 콘텐츠의 출처/판매 플랫폼(쿠팡, 알리 등)을 정의합니다.
 * </p>
 */
@Getter
@RequiredArgsConstructor
public enum PlatformType {

    COUPANG("COUPANG", "쿠팡"),
    ETC("ETC", "기타");

    private final String code; // API 통신용 (시스템 식별자)
    private final String title; // 화면 표시 및 AI 프롬프트용 (한글 명칭)

    /**
     * 서버 -> 클라이언트 응답 시 code 값으로 직렬화합니다.
     * 예: { "platformType": "COUPANG" }
     */
    @JsonValue
    public String getCode() {
        return code;
    }

    /**
     * 클라이언트 -> 서버 요청 시 대소문자 구분 없이 Enum으로 변환합니다.
     * 예: "coupang", "Coupang" -> PlatformType.COUPANG
     */
    @JsonCreator
    public static PlatformType from(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Stream.of(PlatformType.values())
                .filter(p -> p.code.equalsIgnoreCase(value))
                .findFirst()
                .orElse(PlatformType.ETC); // 매칭되는 값이 없으면 기본값(기타) 처리
    }
}
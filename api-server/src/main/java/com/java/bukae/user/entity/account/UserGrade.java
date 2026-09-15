package com.java.bukae.user.entity.account;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Set;

/**
 * [사용자 구독 등급]
 * <p>
 * 각 등급(Grade)은 여러 기능에 대한 권한(Authority) 집합을 가집니다.
 * </p>
 */
@Getter
@RequiredArgsConstructor
public enum UserGrade {

    /** 무료 회원: 기본 기능만 사용 가능 */
    FREE(Set.of("ROLE_USER")),

    /** 프로 회원: AI 검색 등 고급 기능 사용 가능 */
    PRO(Set.of("ROLE_USER", "ROLE_PRO_USER", "CAN_USE_AI_SEARCH")),

    /** 프리미엄 회원: 모든 기능 무제한 접근 가능 */
    PREMIUM(Set.of("ROLE_USER", "ROLE_PRO_USER", "ROLE_PREMIUM_USER", "CAN_USE_AI_SEARCH", "UNLIMITED_API"));

    private final Set<String> authorities;

}

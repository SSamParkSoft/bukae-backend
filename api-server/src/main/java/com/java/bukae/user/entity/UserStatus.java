package com.java.bukae.user.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum UserStatus {
    ACTIVE("정상"),     // 서비스 이용 가능
    BANNED("정지"),     // 운영 정책 위반으로 차단됨
    WITHDRAWN("탈퇴");  // 회원 탈퇴 (데이터 보관 기간 중)

    private final String description;
}
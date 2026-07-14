package com.java.bukae.user.entity.account;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * [멤버십 정보 (Value Object)]
 * <p>
 * 사용자 권한 표시용 등급·만료 projection을 관리합니다. 구독의 권위 상태는
 * {@code Subscription}이며 이 값 객체를 결제·구독 상태 머신의 기준으로 사용하지 않습니다.
 * User 엔티티에 임베디드(@Embeddable) 타입으로 포함됩니다.
 * </p>
 */
@Getter
@Embeddable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class Membership {

    @Enumerated(EnumType.STRING)
    private UserGrade grade;

    private LocalDateTime expiredAt;

    private boolean autoRenewal;

    /**
     * 기본 무료 멤버십 생성 (Factory Method)
     */
    public static Membership createDefault() {
        return new Membership(UserGrade.FREE, null, false);
    }

    /**
     * 유효한 유료 구독 상태인지 확인
     */
    public boolean isActive() {
        if (grade == UserGrade.FREE) {
            return true; // 무료 등급은 항상 활성 (만료 개념 없음)
        }
        return expiredAt != null && expiredAt.isAfter(LocalDateTime.now());
    }
}

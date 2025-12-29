package com.java.bukae.user.entity;

import com.java.bukae.common.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * [리프레시 토큰 엔티티]
 * 역할: Stateless JWT 환경에서 세션 무효화 및 RTR 정책을 위한 상태 저장소
 */
@Entity
@Table(name = "refresh_tokens", indexes = {
        @Index(name = "idx_rt_token_value", columnList = "tokenValue"), // 토큰 검증 시 고속 조회
        @Index(name = "idx_rt_user_id", columnList = "userId")          // 특정 유저의 세션 제어용
})
@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 500) // JWT 길이를 고려한 넉넉한 길이
    private String tokenValue;

    @Column(nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Column(nullable = false)
    private LocalDateTime expiryDate;

    // ================= [Business Logic] =================

    /**
     * 토큰 값과 만료 시간을 갱신합니다. (RTR 정책 반영)
     */
    public void updateToken(String newToken, long expirationMs) {
        this.tokenValue = newToken;
        // 밀리초(ms) 단위를 LocalDateTime 으로 변환하여 저장
        this.expiryDate = LocalDateTime.now().plusNanos(expirationMs * 1_000_000L);
    }

    /**
     * 토큰이 만료되었는지 확인합니다.
     */
    public boolean isExpired() {
        return expiryDate.isBefore(LocalDateTime.now());
    }
}
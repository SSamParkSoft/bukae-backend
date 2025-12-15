package com.java.bukae.user.entity;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "users")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@EntityListeners(AuditingEntityListener.class)
public class User {

    // --- 기본 정보 ---

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "uuid")
    private UUID id; // 사용자 고유 식별자

    @Column(nullable = false, unique = true)
    private String email; // 로그인 이메일 (ID 역할)

    @Column(nullable = false)
    private String name; // 사용자 이름 (닉네임)

    @Column(columnDefinition = "TEXT")
    private String profileImageUrl; // 프로필 이미지 URL

    // --- 소셜 로그인 정보 ---

    @Column(nullable = false)
    private String provider; // 가입 경로 (google, kakao 등)

    @Column(nullable = false)
    private String providerId; // 소셜 서비스 측의 유저 고유 ID

    // --- 계정 상태 및 권한 ---

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE; // 계정 상태 (활성, 정지, 탈퇴)

    @ElementCollection(fetch = FetchType.EAGER)
    @Enumerated(EnumType.STRING)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "role")
    @Builder.Default
    private Set<Role> roles = new HashSet<>(); // 사용자 권한 목록 (USER, ADMIN)

    // --- 약관 및 활동 정보 ---

    @Column(nullable = false)
    @Builder.Default
    private boolean agreeMarketing = false; // 마케팅 정보 수신 동의 여부

    @Column
    private LocalDateTime lastLoginAt; // 마지막 로그인 시간

    @CreatedDate
    @Column(updatable = false, nullable = false)
    private LocalDateTime createdAt; // 가입일

    @LastModifiedDate
    @Column(nullable = false)
    private LocalDateTime updatedAt; // 회원정보 수정일

    // ================= [비즈니스 로직] =================

    /**
     * 권한 추가
     */
    public void addRole(Role role) {
        this.roles.add(role);
    }

    /**
     * 프로필 정보 동기화 (OAuth 로그인 시)
     */
    public User updateProfile(String name, String profileImageUrl) {
        this.name = name;
        this.profileImageUrl = profileImageUrl;
        return this;
    }

    /**
     * 로그인 성공 시 마지막 접속 시간 갱신
     */
    public void updateLastLogin() {
        this.lastLoginAt = LocalDateTime.now();
    }

    /**
     * 관리자에 의한 계정 정지
     */
    public void banUser() {
        this.status = UserStatus.BANNED;
    }
}
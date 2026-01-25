package com.java.bukae.security.principal;

import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.util.*;

/**
 * Spring Security 인증 객체 (UserDetails + OAuth2User 통합 구현체).
 * <p>
 * <b>설계 의도:</b>
 * <ol>
 * <li>일반 로그인(UserDetails)과 소셜 로그인(OAuth2User)을 하나의 클래스로 처리하여 인증 로직을 단일화함.</li>
 * <li>JWT 기반 인증이므로 비밀번호(Password)는 메모리에 남기지 않도록 null 처리함.</li>
 * <li>DB의 UserStatus(ACTIVE, BANNED 등)를 Spring Security의 상태 플래그(Enabled,
 * Locked)와 연동함.</li>
 * </ol>
 */
@Getter
public class UserPrincipal implements OAuth2User, UserDetails {

    private final UUID id;
    private final String email;
    private final Collection<? extends GrantedAuthority> authorities;

    // OAuth2 로그인 시에만 값이 존재, 일반 로그인 시에는 빈 Map
    private final Map<String, Object> attributes;

    // 계정 상태 관리 (활성/정지 여부)
    private final UserStatus status;

    private UserPrincipal(
            UUID id,
            String email,
            Collection<? extends GrantedAuthority> authorities,
            Map<String, Object> attributes,
            UserStatus status) {
        this.id = id;
        this.email = email;
        this.authorities = authorities;
        this.attributes = (attributes != null) ? attributes : Collections.emptyMap(); // [NPE 방지] null일 경우 빈 맵 할당
        this.status = status;
    }

    /**
     * User 엔티티로부터 Principal 객체 생성 (Factory Method)
     *
     * @param user       DB 에서 조회한 사용자 엔티티
     * @param attributes OAuth2 로그인 시 가져온 속성값 (일반 로그인은 null or empty)
     */
    public static UserPrincipal create(User user, Map<String, Object> attributes) {
        // 1. 기존 Role 기반 권한 (DB: user_roles)
        Set<GrantedAuthority> authorities = new HashSet<>();
        user.getRoles().forEach(role -> authorities.add(new SimpleGrantedAuthority(role.getKey())));

        // 2. [신규] 구독 등급 기반 권한 (DB: users.grade -> Enum Mapping)
        if (user.getMembership() != null && user.getMembership().getGrade() != null) {
            user.getMembership().getGrade().getAuthorities()
                    .forEach(auth -> authorities.add(new SimpleGrantedAuthority(auth)));
        }

        return new UserPrincipal(
                user.getId(),
                user.getEmail(),
                authorities,
                attributes,
                user.getStatus());
    }

    /**
     * [JWT 검증 시] Token Claims -> Principal 복원 (추가된 메서드)
     * <p>
     * DB 조회 없이 토큰에 있는 정보만으로 인증 객체를 만듭니다.
     * 유효한 서명을 가진 토큰이므로 상태는 ACTIVE로 간주합니다.
     * (보안 강화를 원하면 여기서 DB를 조회하거나, 토큰에 status를 포함해야 함)
     * </p>
     */
    public static UserPrincipal createFromToken(UUID id, String email,
            Collection<? extends GrantedAuthority> authorities) {
        return new UserPrincipal(
                id,
                email,
                authorities,
                null, // JWT 인증 시 attributes(OAuth2 정보)는 불필요하므로 null
                UserStatus.ACTIVE // 토큰이 유효하다면 활성 상태로 간주
        );
    }

    // --- [OAuth2User 구현] ---

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public String getName() {
        return id.toString(); // 식별자로 PK(UUID) 사용
    }

    // --- [UserDetails 구현] ---

    @Override
    public String getUsername() {
        return email;
    }

    /**
     * 비밀번호 반환.
     * <p>
     * JWT 기반 인증에서는 토큰 검증 시 비밀번호가 필요 없으며,
     * 보안상 메모리에 비밀번호를 남기지 않기 위해 null을 반환함.
     */
    @Override
    public String getPassword() {
        return null;
    }

    // --- [계정 상태 검증 로직] ---

    @Override
    public boolean isAccountNonExpired() {
        // 만료 기능 미사용 시 true (필요 시 로직 추가)
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        // 정지된(BANNED) 계정은 잠긴 것으로 처리 -> 로그인 불가
        return this.status != UserStatus.BANNED;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        // 비번 만료 기능 미사용 시 true
        return true;
    }

    @Override
    public boolean isEnabled() {
        // 휴면 계정(DORMANT)이거나 탈퇴(WITHDRAWN) 상태면 비활성화 처리
        return this.status == UserStatus.ACTIVE;
    }
}
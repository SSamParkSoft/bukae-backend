package com.java.bukae.security.admin;

import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class AdminCookieAccessServiceTest {

    @Mock
    private RefreshSessionService refreshSessionService;
    @Mock
    private UserRepository userRepository;

    @Test
    @DisplayName("활성 관리자 refresh session이면 접근을 허용한다")
    void verifyRefreshSession_shouldAllowActiveAdmin() {
        UUID userId = UUID.randomUUID();
        given(refreshSessionService.findActiveUserId("refresh-token")).willReturn(Optional.of(userId));
        given(userRepository.findById(userId)).willReturn(Optional.of(user(userId, Role.ADMIN, UserStatus.ACTIVE)));

        AdminCookieAccessService service = new AdminCookieAccessService(refreshSessionService, userRepository);

        AdminCookieAccessService.AdminCookieAccess access = service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isTrue();
        assertThat(access.admin()).isTrue();
        assertThat(access.userId()).isEqualTo(userId);
    }

    @Test
    @DisplayName("일반 사용자는 인증되어 있어도 접근을 거부한다")
    void verifyRefreshSession_shouldRejectNonAdmin() {
        UUID userId = UUID.randomUUID();
        given(refreshSessionService.findActiveUserId("refresh-token")).willReturn(Optional.of(userId));
        given(userRepository.findById(userId)).willReturn(Optional.of(user(userId, Role.USER, UserStatus.ACTIVE)));

        AdminCookieAccessService service = new AdminCookieAccessService(refreshSessionService, userRepository);

        AdminCookieAccessService.AdminCookieAccess access = service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isTrue();
        assertThat(access.admin()).isFalse();
        assertThat(access.userId()).isEqualTo(userId);
    }

    @Test
    @DisplayName("비활성 사용자는 비인증으로 처리한다")
    void verifyRefreshSession_shouldRejectInactiveUserAsUnauthenticated() {
        UUID userId = UUID.randomUUID();
        given(refreshSessionService.findActiveUserId("refresh-token")).willReturn(Optional.of(userId));
        given(userRepository.findById(userId)).willReturn(Optional.of(user(userId, Role.ADMIN, UserStatus.WITHDRAWN)));

        AdminCookieAccessService service = new AdminCookieAccessService(refreshSessionService, userRepository);

        AdminCookieAccessService.AdminCookieAccess access = service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isFalse();
        assertThat(access.admin()).isFalse();
        assertThat(access.userId()).isNull();
    }

    @Test
    @DisplayName("refresh session이 없으면 비인증 상태로 판단한다")
    void verifyRefreshSession_shouldRejectMissingSession() {
        given(refreshSessionService.findActiveUserId("refresh-token")).willReturn(Optional.empty());

        AdminCookieAccessService service = new AdminCookieAccessService(refreshSessionService, userRepository);

        AdminCookieAccessService.AdminCookieAccess access = service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isFalse();
        assertThat(access.admin()).isFalse();
    }

    private User user(UUID userId, Role role, UserStatus status) {
        return User.builder()
                .id(userId)
                .email(role.name().toLowerCase() + "@bukae.test")
                .name(role.name())
                .provider("google")
                .providerId(UUID.randomUUID().toString())
                .status(status)
                .roles(Set.of(role))
                .build();
    }
}

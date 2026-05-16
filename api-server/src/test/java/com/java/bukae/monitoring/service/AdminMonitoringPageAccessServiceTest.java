package com.java.bukae.monitoring.service;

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
class AdminMonitoringPageAccessServiceTest {

    @Mock
    private RefreshSessionService refreshSessionService;
    @Mock
    private UserRepository userRepository;

    @Test
    @DisplayName("활성 관리자 refresh session이면 페이지 접근을 허용한다")
    void verifyRefreshSession_shouldAllowActiveAdmin() {
        UUID userId = UUID.randomUUID();
        given(refreshSessionService.findActiveUserId("refresh-token")).willReturn(Optional.of(userId));
        given(userRepository.findById(userId)).willReturn(Optional.of(user(Role.ADMIN, UserStatus.ACTIVE)));

        AdminMonitoringPageAccessService service = new AdminMonitoringPageAccessService(
                refreshSessionService,
                userRepository);

        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access =
                service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isTrue();
        assertThat(access.admin()).isTrue();
    }

    @Test
    @DisplayName("일반 사용자는 인증되어 있어도 페이지 접근을 거부한다")
    void verifyRefreshSession_shouldRejectNonAdmin() {
        UUID userId = UUID.randomUUID();
        given(refreshSessionService.findActiveUserId("refresh-token")).willReturn(Optional.of(userId));
        given(userRepository.findById(userId)).willReturn(Optional.of(user(Role.USER, UserStatus.ACTIVE)));

        AdminMonitoringPageAccessService service = new AdminMonitoringPageAccessService(
                refreshSessionService,
                userRepository);

        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access =
                service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isTrue();
        assertThat(access.admin()).isFalse();
    }

    @Test
    @DisplayName("refresh session이 없으면 비인증 상태로 판단한다")
    void verifyRefreshSession_shouldRejectMissingSession() {
        given(refreshSessionService.findActiveUserId("refresh-token")).willReturn(Optional.empty());

        AdminMonitoringPageAccessService service = new AdminMonitoringPageAccessService(
                refreshSessionService,
                userRepository);

        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access =
                service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isFalse();
        assertThat(access.admin()).isFalse();
    }

    private User user(Role role, UserStatus status) {
        return User.builder()
                .id(UUID.randomUUID())
                .email(role.name().toLowerCase() + "@bukae.test")
                .name(role.name())
                .provider("google")
                .providerId(UUID.randomUUID().toString())
                .status(status)
                .roles(Set.of(role))
                .build();
    }
}

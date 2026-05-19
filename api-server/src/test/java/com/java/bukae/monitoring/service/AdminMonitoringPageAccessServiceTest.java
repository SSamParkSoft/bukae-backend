package com.java.bukae.monitoring.service;

import com.java.bukae.security.admin.AdminCookieAccessService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class AdminMonitoringPageAccessServiceTest {

    @Mock
    private AdminCookieAccessService adminCookieAccessService;

    @Test
    @DisplayName("활성 관리자 refresh session이면 페이지 접근을 허용한다")
    void verifyRefreshSession_shouldAllowActiveAdmin() {
        UUID userId = UUID.randomUUID();
        given(adminCookieAccessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminCookieAccessService.AdminCookieAccess.allowed(userId));

        AdminMonitoringPageAccessService service = new AdminMonitoringPageAccessService(adminCookieAccessService);

        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access =
                service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isTrue();
        assertThat(access.admin()).isTrue();
    }

    @Test
    @DisplayName("일반 사용자는 인증되어 있어도 페이지 접근을 거부한다")
    void verifyRefreshSession_shouldRejectNonAdmin() {
        UUID userId = UUID.randomUUID();
        given(adminCookieAccessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminCookieAccessService.AdminCookieAccess.forbidden(userId));

        AdminMonitoringPageAccessService service = new AdminMonitoringPageAccessService(adminCookieAccessService);

        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access =
                service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isTrue();
        assertThat(access.admin()).isFalse();
    }

    @Test
    @DisplayName("refresh session이 없으면 비인증 상태로 판단한다")
    void verifyRefreshSession_shouldRejectMissingSession() {
        given(adminCookieAccessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminCookieAccessService.AdminCookieAccess.unauthenticated());

        AdminMonitoringPageAccessService service = new AdminMonitoringPageAccessService(adminCookieAccessService);

        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access =
                service.verifyRefreshSession("refresh-token");

        assertThat(access.authenticated()).isFalse();
        assertThat(access.admin()).isFalse();
    }
}

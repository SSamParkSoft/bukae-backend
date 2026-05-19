package com.java.bukae.monitoring.service;

import com.java.bukae.security.admin.AdminCookieAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminMonitoringPageAccessService {

    private final AdminCookieAccessService adminCookieAccessService;

    public AdminMonitoringPageAccess verifyRefreshSession(String rawRefreshToken) {
        AdminCookieAccessService.AdminCookieAccess access =
                adminCookieAccessService.verifyRefreshSession(rawRefreshToken);
        return new AdminMonitoringPageAccess(access.authenticated(), access.admin());
    }

    public record AdminMonitoringPageAccess(boolean authenticated, boolean admin) {
        public static AdminMonitoringPageAccess allowed() {
            return new AdminMonitoringPageAccess(true, true);
        }

        public static AdminMonitoringPageAccess forbidden() {
            return new AdminMonitoringPageAccess(true, false);
        }

        public static AdminMonitoringPageAccess unauthenticated() {
            return new AdminMonitoringPageAccess(false, false);
        }
    }
}

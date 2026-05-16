package com.java.bukae.monitoring.service;

import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminMonitoringPageAccessService {

    private final RefreshSessionService refreshSessionService;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public AdminMonitoringPageAccess verifyRefreshSession(String rawRefreshToken) {
        return refreshSessionService.findActiveUserId(rawRefreshToken)
                .flatMap(userRepository::findById)
                .map(this::resolveAccess)
                .orElse(AdminMonitoringPageAccess.unauthenticated());
    }

    private AdminMonitoringPageAccess resolveAccess(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            return AdminMonitoringPageAccess.unauthenticated();
        }
        if (!user.getRoles().contains(Role.ADMIN)) {
            return AdminMonitoringPageAccess.forbidden();
        }
        return AdminMonitoringPageAccess.allowed();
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

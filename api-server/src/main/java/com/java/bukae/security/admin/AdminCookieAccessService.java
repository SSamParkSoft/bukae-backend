package com.java.bukae.security.admin;

import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AdminCookieAccessService {

    private final RefreshSessionService refreshSessionService;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public AdminCookieAccess verifyRefreshSession(String rawRefreshToken) {
        return refreshSessionService.findActiveUserId(rawRefreshToken)
                .flatMap(userRepository::findById)
                .map(this::resolveAccess)
                .orElse(AdminCookieAccess.unauthenticated());
    }

    private AdminCookieAccess resolveAccess(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            return AdminCookieAccess.unauthenticated();
        }
        if (!user.getRoles().contains(Role.ADMIN)) {
            return AdminCookieAccess.forbidden(user.getId());
        }
        return AdminCookieAccess.allowed(user.getId());
    }

    public record AdminCookieAccess(boolean authenticated, boolean admin, UUID userId) {
        public static AdminCookieAccess allowed(UUID userId) {
            return new AdminCookieAccess(true, true, userId);
        }

        public static AdminCookieAccess forbidden(UUID userId) {
            return new AdminCookieAccess(true, false, userId);
        }

        public static AdminCookieAccess unauthenticated() {
            return new AdminCookieAccess(false, false, null);
        }
    }
}

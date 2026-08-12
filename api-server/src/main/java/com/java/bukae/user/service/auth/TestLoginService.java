package com.java.bukae.user.service.auth;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.auth.LoginRequest;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Narrow review-login bridge for one pre-provisioned ACTIVE app user.
 * This is intentionally not a general credential-account implementation.
 */
@Service
@RequiredArgsConstructor
public class TestLoginService {

    static final UUID TEST_USER_ID = UUID.fromString("00000000-0000-4000-8000-202608120001");
    private static final String TEST_LOGIN_ID = "test";
    private static final String TEST_LOGIN_PASSWORD = "test1234";

    private final UserRepository userRepository;
    private final AuthService authService;

    @Transactional
    public TokenReissueResult login(LoginRequest request, HttpServletRequest httpRequest) {
        if (!TEST_LOGIN_ID.equals(request.id()) || !TEST_LOGIN_PASSWORD.equals(request.password())) {
            throw loginFailed();
        }

        User user = userRepository.findWithRolesById(TEST_USER_ID)
                .filter(candidate -> candidate.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(this::loginFailed);

        return authService.issueLoginTokens(user, httpRequest);
    }

    private BusinessException loginFailed() {
        return new BusinessException(ErrorCode.LOGIN_FAILED);
    }
}

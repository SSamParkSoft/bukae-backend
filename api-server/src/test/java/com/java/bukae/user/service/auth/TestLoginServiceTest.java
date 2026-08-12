package com.java.bukae.user.service.auth;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.auth.LoginRequest;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TestLoginServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private AuthService authService;
    @Mock
    private HttpServletRequest request;

    @Test
    void login_shouldUseLiteralCredentialAndFixedActiveUser() {
        User user = User.builder()
                .id(TestLoginService.TEST_USER_ID)
                .email("test@example.com")
                .name("Test User")
                .status(UserStatus.ACTIVE)
                .build();
        given(userRepository.findWithRolesById(TestLoginService.TEST_USER_ID)).willReturn(Optional.of(user));
        given(authService.issueLoginTokens(user, request))
                .willReturn(TokenReissueResult.of("access", 3600, "refresh", 604800));

        TestLoginService service = new TestLoginService(userRepository, authService);

        service.login(new LoginRequest("test", "test1234"), request);

        verify(userRepository).findWithRolesById(TestLoginService.TEST_USER_ID);
        verify(authService).issueLoginTokens(user, request);
    }

    @Test
    void login_shouldReturnGenericFailureWithoutLookingUpUserWhenCredentialMismatches() {
        TestLoginService service = new TestLoginService(userRepository, authService);

        assertThatThrownBy(() -> service.login(new LoginRequest("wrong", "wrong"), request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_FAILED);

        verify(userRepository, never()).findWithRolesById(any());
        verify(authService, never()).issueLoginTokens(any(), any());
    }

    @Test
    void login_shouldReturnGenericFailureForInactiveFixedUser() {
        User user = User.builder()
                .id(TestLoginService.TEST_USER_ID)
                .email("test@example.com")
                .name("Test User")
                .status(UserStatus.WITHDRAWN)
                .build();
        given(userRepository.findWithRolesById(TestLoginService.TEST_USER_ID)).willReturn(Optional.of(user));
        TestLoginService service = new TestLoginService(userRepository, authService);

        assertThatThrownBy(() -> service.login(new LoginRequest("test", "test1234"), request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_FAILED);

        verify(authService, never()).issueLoginTokens(any(), any());
    }
}

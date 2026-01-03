package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserService userService;

    @Test
    @DisplayName("이메일로 사용자를 정상 조회한다")
    void getByEmail_shouldReturnUser() {
        // given
        String email = "test@example.com";
        User user = User.builder().email(email).build();
        given(userRepository.findWithRolesByEmail(email)).willReturn(Optional.of(user));

        // when
        User result = userService.getByEmail(email);

        // then
        assertThat(result.getEmail()).isEqualTo(email);
    }

    @Test
    @DisplayName("존재하지 않는 이메일은 예외(USER_NOT_FOUND)를 던진다")
    void getByEmail_shouldThrow_whenNotFound() {
        // given
        String email = "unknown@example.com";
        given(userRepository.findWithRolesByEmail(email)).willReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> userService.getByEmail(email))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.USER_NOT_FOUND);
    }

    @Test
    @DisplayName("ID로 사용자를 정상 조회한다")
    void getById_shouldReturnUser() {
        // given
        UUID id = UUID.randomUUID();
        User user = User.builder().id(id).build();
        given(userRepository.findWithRolesById(id)).willReturn(Optional.of(user));

        // when
        User result = userService.getById(id);

        // then
        assertThat(result.getId()).isEqualTo(id);
    }

    @Test
    @DisplayName("존재하지 않는 ID 조회 시 예외를 던진다 (데이터 무결성 보호)")
    void getById_shouldThrow_whenNotFound() {
        // given
        UUID id = UUID.randomUUID();
        given(userRepository.findWithRolesById(id)).willReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> userService.getById(id))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.USER_NOT_FOUND);
    }

    @Test
    @DisplayName("사용자 저장 시 Repository가 호출된다")
    void saveOrUpdate_shouldCallSave() {
        // given
        User user = User.builder().email("new@example.com").build();
        given(userRepository.save(any(User.class))).willReturn(user);

        // when
        User saved = userService.saveOrUpdate(user);

        // then
        verify(userRepository).save(user);
        assertThat(saved.getEmail()).isEqualTo("new@example.com");
    }
}

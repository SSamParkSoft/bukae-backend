package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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

/**
 * <h2>UserService 단위 테스트</h2>
 * <p>
 * 사용자(User) 도메인의 핵심 비즈니스 로직을 검증합니다.
 * 주요 검증 항목:
 * <ul>
 * <li>사용자 조회 (이메일/ID) 및 예외 처리 (USER_NOT_FOUND)</li>
 * <li>사용자 저장 및 갱신 로직 (Upsert)</li>
 * </ul>
 * </p>
 */
@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserService userService;

    @Nested
    @DisplayName("User Lookup Tests")
    class UserLookupTest {

        @Test
        @DisplayName("getByEmail_shouldReturnUser_whenExists: 이메일로 사용자를 정상 조회한다")
        void getByEmail_shouldReturnUser_whenExists() {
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
        @DisplayName("getByEmail_shouldThrow_whenNotFound: 존재하지 않는 이메일은 예외(USER_NOT_FOUND)를 던진다")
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
        @DisplayName("getById_shouldReturnUser_whenExists: ID로 사용자를 정상 조회한다")
        void getById_shouldReturnUser_whenExists() {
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
        @DisplayName("getById_shouldThrow_whenNotFound: 존재하지 않는 ID 조회 시 예외를 던진다 (데이터 무결성 보호)")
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
    }

    @Nested
    @DisplayName("User Persistence Tests")
    class UserPersistenceTest {

        @Test
        @DisplayName("saveOrUpdate_shouldCreateUser_whenNew: ID가 없는 사용자는 신규 생성(Insert) 로그를 남기고 저장된다")
        void saveOrUpdate_shouldCreateUser_whenNew() {
            // given
            User newUser = User.builder()
                    .email("new@example.com")
                    .build(); // ID is null

            User savedUser = User.builder()
                    .id(UUID.randomUUID())
                    .email("new@example.com")
                    .build();

            given(userRepository.save(any(User.class))).willReturn(savedUser);

            // when
            User result = userService.saveOrUpdate(newUser);

            // then
            verify(userRepository).save(newUser);
            assertThat(result.getId()).isNotNull();
            assertThat(result.getEmail()).isEqualTo("new@example.com");
        }

        @Test
        @DisplayName("saveOrUpdate_shouldUpdateUser_whenExists: ID가 있는 사용자는 정보 갱신(Update) 로그를 남기고 저장된다")
        void saveOrUpdate_shouldUpdateUser_whenExists() {
            // given
            UUID existingId = UUID.randomUUID();
            User existingUser = User.builder()
                    .id(existingId)
                    .email("existing@example.com")
                    .build();

            given(userRepository.save(any(User.class))).willReturn(existingUser);

            // when
            User result = userService.saveOrUpdate(existingUser);

            // then
            verify(userRepository).save(existingUser);
            assertThat(result.getId()).isEqualTo(existingId);
        }
    }
}

package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.user.dto.mall.MallConfigRequest;
import com.java.bukae.user.dto.mall.MallConfigResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.mall.UserMallConfig;
import com.java.bukae.user.repository.mall.UserMallConfigRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.mall.UserMallConfigService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * <h2>UserMallConfigService 단위 테스트</h2>
 * <p>
 * 사용자별 쇼핑몰 설정(UserMallConfig)의 생명주기를 검증합니다.
 * 주요 검증 항목:
 * <ul>
 * <li><b>Upsert 로직</b>: 설정 생성과 갱신의 분기 처리</li>
 * <li><b>유효성 검증</b>: 잘못된 MallType 처리, 존재하지 않는 사용자 예외 처리</li>
 * <li><b>조회 로직</b>: 사용자별 전체 설정 목록 조회</li>
 * </ul>
 * </p>
 */
@ExtendWith(MockitoExtension.class)
class UserMallConfigServiceTest {

        @Mock
        private UserMallConfigRepository configRepository;

        @Mock
        private UserRepository userRepository;

        @InjectMocks
        private UserMallConfigService service;

        @Nested
        @DisplayName("Save or Update Config Tests")
        class SaveOrUpdateTest {

                @Test
                @DisplayName("saveOrUpdateConfig_shouldCreate_whenConfigNotExists: 설정이 없으면 신규 생성하고 저장한다")
                void saveOrUpdateConfig_shouldCreate_whenConfigNotExists() {
                        // given
                        UUID userId = UUID.randomUUID();
                        MallConfigRequest request = new MallConfigRequest("COUPANG", "new-id");
                        User user = User.builder().id(userId).build();

                        // Mock: Config Not Exists
                        given(configRepository.findByUserIdAndMallType(userId, MallType.COUPANG))
                                        .willReturn(Optional.empty());

                        // Mock: User Exists
                        given(userRepository.findById(userId)).willReturn(Optional.of(user));

                        // Mock: Save
                        given(configRepository.save(any(UserMallConfig.class)))
                                        .willAnswer(invocation -> invocation.getArgument(0));

                        // when
                        MallConfigResponse response = service.saveOrUpdateConfig(userId, request);

                        // then
                        assertThat(response.mallType()).isEqualTo("COUPANG");
                        assertThat(response.trackingId()).isEqualTo("new-id");

                        verify(userRepository).findById(userId); // 신규 생성이므로 유저 조회 필수
                        verify(configRepository).save(any(UserMallConfig.class));
                }

                @Test
                @DisplayName("saveOrUpdateConfig_shouldUpdate_whenConfigExists: 이미 설정이 존재하면 값을 갱신한다")
                void saveOrUpdateConfig_shouldUpdate_whenConfigExists() {
                        // given
                        UUID userId = UUID.randomUUID();
                        MallConfigRequest request = new MallConfigRequest("ALI_EXPRESS", "updated-id");

                        UserMallConfig existingConfig = UserMallConfig.builder()
                                        .mallType(MallType.ALI_EXPRESS)
                                        .trackingId("old-id")
                                        .build();

                        // Mock: Config Exists
                        given(configRepository.findByUserIdAndMallType(userId, MallType.ALI_EXPRESS))
                                        .willReturn(Optional.of(existingConfig));

                        // Mock: Save
                        given(configRepository.save(existingConfig)).willReturn(existingConfig);

                        // when
                        MallConfigResponse response = service.saveOrUpdateConfig(userId, request);

                        // then
                        assertThat(response.trackingId()).isEqualTo("updated-id"); // Updated
                        assertThat(existingConfig.getTrackingId()).isEqualTo("updated-id"); // Dirty Checked

                        verify(userRepository, never()).findById(any(UUID.class)); // 갱신이므로 유저 조회 불필요
                        verify(configRepository).save(existingConfig);
                }

                @Test
                @DisplayName("saveOrUpdateConfig_shouldThrow_whenUserNotFoundForCreate: 신규 생성 시 유저가 없으면 예외를 던진다")
                void saveOrUpdateConfig_shouldThrow_whenUserNotFoundForCreate() {
                        // given
                        UUID userId = UUID.randomUUID();
                        MallConfigRequest request = new MallConfigRequest("COUPANG", "id");

                        given(configRepository.findByUserIdAndMallType(userId, MallType.COUPANG))
                                        .willReturn(Optional.empty()); // New Config

                        given(userRepository.findById(userId)).willReturn(Optional.empty()); // User Not Found

                        // when & then
                        assertThatThrownBy(() -> service.saveOrUpdateConfig(userId, request))
                                        .isInstanceOf(BusinessException.class)
                                        .extracting("errorCode")
                                        .isEqualTo(ErrorCode.USER_NOT_FOUND);
                }

                @Test
                @DisplayName("saveOrUpdateConfig_shouldThrow_whenInvalidMallType: 유효하지 않은 쇼핑몰 타입이 전달되면 예외를 던진다")
                void saveOrUpdateConfig_shouldThrow_whenInvalidMallType() {
                        // given
                        UUID userId = UUID.randomUUID();
                        MallConfigRequest request = new MallConfigRequest("INVALID_MALL", "id");

                        // when & then
                        assertThatThrownBy(() -> service.saveOrUpdateConfig(userId, request))
                                        .isInstanceOf(IllegalArgumentException.class);
                }
        }

        @Nested
        @DisplayName("Get Configs Tests")
        class GetConfigsTest {

                @Test
                @DisplayName("getConfigsByUserId_shouldReturnAllConfigs: 유저의 모든 쇼핑몰 설정을 반환한다")
                void getConfigsByUserId_shouldReturnAllConfigs() {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserMallConfig c1 = UserMallConfig.builder().mallType(MallType.COUPANG).trackingId("id1")
                                        .build();
                        UserMallConfig c2 = UserMallConfig.builder().mallType(MallType.ALI_EXPRESS).trackingId("id2")
                                        .build();

                        given(configRepository.findAllByUserId(userId)).willReturn(List.of(c1, c2));

                        // when
                        List<MallConfigResponse> results = service.getConfigsByUserId(userId);

                        // then
                        assertThat(results).hasSize(2)
                                        .extracting(MallConfigResponse::trackingId)
                                        .containsExactlyInAnyOrder("id1", "id2");
                }
        }
}

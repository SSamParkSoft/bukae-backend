package com.java.bukae.user.service;

import com.java.bukae.product.entity.MallType;
import com.java.bukae.user.dto.MallConfigRequest;
import com.java.bukae.user.dto.MallConfigResponse;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.entity.UserMallConfig;
import com.java.bukae.user.repository.UserMallConfigRepository;
import com.java.bukae.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserMallConfigServiceTest {

    @Mock
    private UserMallConfigRepository configRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserMallConfigService service;

    @Test
    @DisplayName("설정이 없으면 유저를 찾아 새로 생성 저장한다")
    void saveOrUpdateConfig_shouldCreateNew_whenNotExists() {
        // given
        UUID userId = UUID.randomUUID();
        MallConfigRequest request = new MallConfigRequest("COUPANG", "new-id");
        User user = User.builder().id(userId).build();

        given(configRepository.findByUserIdAndMallType(userId, MallType.COUPANG)).willReturn(Optional.empty());
        given(userRepository.findById(userId)).willReturn(Optional.of(user));

        // Mock save to return what passed to it (or close enough)
        given(configRepository.save(any(UserMallConfig.class))).willAnswer(invocation -> {
            UserMallConfig c = invocation.getArgument(0);
            // mock ID injection logic if JPA
            return c;
        });

        // when
        MallConfigResponse response = service.saveOrUpdateConfig(userId, request);

        // then
        assertThat(response.mallType()).isEqualTo("COUPANG");
        assertThat(response.trackingId()).isEqualTo("new-id");
        verify(userRepository).findById(userId); // 유저 조회 호출됨
    }

    @Test
    @DisplayName("이미 설정이 있으면 트래킹 ID만 업데이트한다")
    void saveOrUpdateConfig_shouldUpdate_whenExists() {
        // given
        UUID userId = UUID.randomUUID();
        MallConfigRequest request = new MallConfigRequest("ALI_EXPRESS", "updated-id");

        // Existing mock
        UserMallConfig existing = UserMallConfig.builder()
                .mallType(MallType.ALI_EXPRESS)
                .trackingId("old-id")
                .build();

        given(configRepository.findByUserIdAndMallType(userId, MallType.ALI_EXPRESS)).willReturn(Optional.of(existing));
        given(configRepository.save(existing)).willReturn(existing);

        // when
        MallConfigResponse response = service.saveOrUpdateConfig(userId, request);

        // then
        assertThat(response.trackingId()).isEqualTo("updated-id"); // 변경된 ID
        assertThat(response.mallType()).isEqualTo("ALI_EXPRESS");
    }

    @Test
    @DisplayName("유저별 설정 목록을 정상 조회한다")
    void getConfigsByUserId_shouldReturnList() {
        // given
        UUID userId = UUID.randomUUID();
        UserMallConfig c1 = UserMallConfig.builder().mallType(MallType.COUPANG).trackingId("id1").build();
        UserMallConfig c2 = UserMallConfig.builder().mallType(MallType.ALI_EXPRESS).trackingId("id2").build();

        given(configRepository.findAllByUserId(userId)).willReturn(List.of(c1, c2));

        // when
        List<MallConfigResponse> results = service.getConfigsByUserId(userId);

        // then
        assertThat(results).hasSize(2);
        assertThat(results).extracting("trackingId").contains("id1", "id2");
    }
}

package com.java.bukae.user.entity.mall;

import com.java.bukae.product.entity.MallType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserMallConfigTest {

        @Test
        @DisplayName("트래킹 ID 업데이트 시 값이 정상이면 변경된다")
        void updateTrackingId_shouldUpdate_whenValid() {
                // given
                UserMallConfig config = UserMallConfig.builder()
                                .mallType(MallType.COUPANG)
                                .trackingId("old-id")
                                .build();

                // when
                config.updateTrackingId("new-id");

                // then
                assertThat(config.getTrackingId()).isEqualTo("new-id");
        }

        @Test
        @DisplayName("트래킹 ID가 빈 값이면 예외(IllegalArgumentException)를 던진다")
        void updateTrackingId_shouldThrow_whenEmpty() {
                // given
                UserMallConfig config = UserMallConfig.builder()
                                .mallType(MallType.COUPANG)
                                .trackingId("old-id")
                                .build();

                // when & then
                assertThatThrownBy(() -> config.updateTrackingId(""))
                                .isInstanceOf(IllegalArgumentException.class)
                                .hasMessage("트래킹 ID는 필수입니다.");

                assertThatThrownBy(() -> config.updateTrackingId(null))
                                .isInstanceOf(IllegalArgumentException.class)
                                .hasMessage("트래킹 ID는 필수입니다.");
        }
}

package com.java.bukae.user.entity.mall;

import com.java.bukae.common.BaseTimeEntity;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.user.entity.account.User;
import jakarta.persistence.*;
import lombok.*;

/**
 * <h2>사용자별 쇼핑몰 설정 엔티티</h2>
 * <p>
 * 특정 사용자가 각 쇼핑몰(AliExpress 등)에 대해 가지는 제휴 트래킹 ID를 관리합니다.
 * </p>
 */
@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) // 무분별한 생성 방지 (JPA 스펙)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "user_mall_config", uniqueConstraints = {
                @UniqueConstraint(name = "uk_user_mall_type", // 유저 한 명당 몰 하나당 설정은 '단 하나'
                                columnNames = { "user_id", "mall_type" })
})
public class UserMallConfig extends BaseTimeEntity {

        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        /**
         * 설정 소유자 (User)
         * [Optimization] 반드시 FetchType.LAZY를 사용하여 불필요한 Join을 방지합니다.
         */
        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "user_id", nullable = false, foreignKey = @ForeignKey(name = "fk_user_mall_config_user"))
        private User user;

        /**
         * 쇼핑몰 타입
         * [Best Practice] EnumType.STRING을 사용하여 순서 변경에 따른 데이터 오염 방지
         */
        @Enumerated(EnumType.STRING)
        @Column(name = "mall_type", nullable = false, length = 30)
        private MallType mallType;

        /**
         * 제휴 마케팅용 트래킹 ID
         */
        @Column(name = "tracking_id", nullable = false, length = 100)
        private String trackingId;

        // ======================================================
        // 도메인 비즈니스 로직 (Domain Method)
        // ======================================================

        /**
         * 트래킹 ID 업데이트
         * setter 대신 명확한 명칭의 비즈니스 메서드를 사용하여 객체의 캡슐화 보호
         */
        public void updateTrackingId(String newTrackingId) {
                if (newTrackingId == null || newTrackingId.isBlank()) {
                        throw new IllegalArgumentException("트래킹 ID는 필수입니다.");
                }
                this.trackingId = newTrackingId;
        }
}
package com.java.bukae.video.entity;

import com.java.bukae.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;

import java.util.UUID;

/**
 * <h2>[Sequence Generator]</h2>
 * <p>
 * 사용자별 고유한 영상 번호(Sequence)를 발급하기 위한 카운터 엔티티입니다.
 * </p>
 *
 * <h3>설계 목적:</h3>
 * <ul>
 * <li><b>동시성 제어:</b> PESSIMISTIC_LOCK을 사용하여 중복 번호 발급 방지</li>
 * <li><b>유저 스코프:</b> 전역 시퀀스가 아닌, 유저 개인별(1, 2, 3...) 번호 관리</li>
 * </ul>
 */
@Entity
@Table(name = "video_counters")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class VideoCounter extends BaseTimeEntity {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID userId;

    @Builder.Default
    @Column(nullable = false)
    private Long count = 0L;

    /**
     * [Atomic Operation]
     * 카운트 값을 1 증가시킵니다. (Service Layer의 Lock 안에서 호출됨)
     */
    public void increase() {
        this.count++;
    }
}
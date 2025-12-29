package com.java.bukae.video.entity;

import com.java.bukae.common.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * <h2>[Upload History]</h2>
 * <p>
 * 생성된 영상이 외부 소셜 미디어(Youtube, Instagram 등)에 업로드된 이력을 관리합니다.
 * </p>
 */
@Entity
@Table(name = "video_posts", indexes = {
        @Index(name = "idx_post_video_id", columnList = "video_id"),
        @Index(name = "idx_post_channel", columnList = "channel")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class VideoPost extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Setter(AccessLevel.PACKAGE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "video_id", nullable = false)
    private Video video;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SocialChannel channel;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String postUrl;
}
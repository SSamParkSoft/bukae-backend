package com.java.bukae.video.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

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
public class VideoPost {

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

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime postedAt;
}
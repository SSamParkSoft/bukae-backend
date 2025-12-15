package com.java.bukae.video.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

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

    // 어떤 영상의 게시물인가?
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "video_id", nullable = false)
    private Video video;

    // 어느 채널에 올렸는가? (Target: 유튜브, 틱톡 등)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SocialChannel channel;

    // 실제 업로드된 게시물 주소 (예: https://youtu.be/...)
    @Column(nullable = false, columnDefinition = "TEXT")
    private String postUrl;

    @CreationTimestamp
    private LocalDateTime postedAt;
}
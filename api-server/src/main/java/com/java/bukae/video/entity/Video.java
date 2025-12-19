package com.java.bukae.video.entity;

import com.java.bukae.studio.entity.PlatformType;
import jakarta.persistence.*;
import lombok.*; // Lombok 전체 Import
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "videos", indexes = {
        @Index(name = "idx_video_user_id", columnList = "userId"),
        @Index(name = "idx_video_studio_job_id", columnList = "studioJobId", unique = true)
})
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Video {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(nullable = false, columnDefinition = "BINARY(16)")
    private UUID userId;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String fileUrl;

    @Column(columnDefinition = "TEXT")
    private String partnersLink;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_platform", length = 50)
    private PlatformType platformType;

    // [수정 2] 클래스 레벨 @Builder 덕분에 @Builder.Default가 정상 작동함
    // -> 빌더 패턴 사용 시에도 new ArrayList<>() 초기화가 보장됨
    @Builder.Default
    @OneToMany(mappedBy = "video", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<VideoPost> posts = new ArrayList<>();

    @Column(nullable = false)
    private Long sequence;

    @Column(unique = true, columnDefinition = "BINARY(16)")
    private UUID studioJobId;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    /**
     * [연관관계 편의 메서드]
     */
    public void addPost(VideoPost post) {
        this.posts.add(post);
        post.setVideo(this);
    }
}
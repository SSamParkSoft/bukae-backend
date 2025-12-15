package com.java.bukae.video.entity;

import com.java.bukae.studio.entity.PlatformType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "videos")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Video {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String fileUrl; // 생성된 최종 영상 URL (CDN)

    @Column(columnDefinition = "TEXT")
    private String partnersLink; // 수익화 링크 (쿠팡 파트너스 URL 등)

    // [수정] ShoppingMall -> PlatformType (상품 출처)
    @Enumerated(EnumType.STRING)
    @Column(name = "source_platform") // 컬럼명도 명확하게 source_platform 추천
    private PlatformType platformType;

    // [추가] 업로드 내역 (OneToMany)
    // VideoPost 안에서 SocialChannel Enum을 사용하게 됨
    @OneToMany(mappedBy = "video", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<VideoPost> posts = new ArrayList<>();

    @Column(nullable = false)
    private Long sequence;

    @Column(unique = true)
    private UUID studioJobId;

    @CreationTimestamp
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    @Builder
    public Video(UUID userId, String title, String description, String fileUrl,
                 String partnersLink, PlatformType platformType, // 타입 변경
                 Long sequence, UUID studioJobId) {
        this.userId = userId;
        this.title = title;
        this.description = description;
        this.fileUrl = fileUrl;
        this.partnersLink = partnersLink;
        this.platformType = platformType; // 필드명 변경
        this.sequence = sequence;
        this.studioJobId = studioJobId;
    }
}
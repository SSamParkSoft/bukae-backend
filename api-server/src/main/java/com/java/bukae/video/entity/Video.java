package com.java.bukae.video.entity;

import com.java.bukae.product.entity.ShoppingMall;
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
    private String fileUrl; // 원본 파일

    @Column(columnDefinition = "TEXT")
    private String partnersLink; // 수익화 링크

    @Enumerated(EnumType.STRING)
    private ShoppingMall shoppingMall;

    // [삭제] private String youtubeUrl;

    // [추가] 업로드 내역 (OneToMany)
    // 영상 하나를 조회할 때 어디어디 올렸는지 같이 보고 싶다면 추가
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
    public Video(UUID userId, String title, String description, String fileUrl, String partnersLink, ShoppingMall shoppingMall, Long sequence, UUID studioJobId) {
        this.userId = userId;
        this.title = title;
        this.description = description;
        this.fileUrl = fileUrl;
        this.partnersLink = partnersLink;
        this.shoppingMall = shoppingMall;
        this.sequence = sequence;
        this.studioJobId = studioJobId;
    }
}
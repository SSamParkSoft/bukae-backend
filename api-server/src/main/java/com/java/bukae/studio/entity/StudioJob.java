package com.java.bukae.studio.entity;

import com.java.bukae.studio.dto.ImageScriptPair;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Entity
@Table(
        name = "studio_jobs",
        indexes = {
                @Index(name = "idx_studio_jobs_user_id", columnList = "userId"), // 유저별 조회 속도 UP
                @Index(name = "idx_studio_jobs_created_at", columnList = "createdAt") // 최신순 정렬 속도 UP
        }
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudioJob {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobType jobType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StudioJobStatus status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<ImageScriptPair> imageScriptPairs;

    @Column(columnDefinition = "TEXT")
    private String progressDetail;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    @Column(length = 2048)
    private String resultVideoUrl;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;
}
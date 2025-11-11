package com.java.bookae.edit.entity;

import com.fasterxml.jackson.annotation.JsonBackReference;
import com.java.bookae.video.entity.Video;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "video_edits")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoEdit {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "video_id", nullable = false)
    @JsonBackReference
    private Video video;

    @Column(nullable = false)
    private String rawVideoUrl;

    @Column(nullable = false)
    private String productUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VideoEditStatus status;

    private String finalVideoUrl;

    @Column(columnDefinition = "TEXT")
    private String progressDetail;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;
}

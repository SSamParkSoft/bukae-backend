package com.java.bukae.video.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@Table(name = "video_counters")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VideoCounter {

    @Id
    private UUID userId; // [수정] UUID 타입

    @Column(nullable = false)
    private Long count;

    public void increase() {
        this.count++;
    }
}
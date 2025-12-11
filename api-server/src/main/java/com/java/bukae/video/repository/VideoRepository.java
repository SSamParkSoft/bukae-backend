package com.java.bukae.video.repository;

import com.java.bukae.video.entity.Video;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface VideoRepository extends JpaRepository<Video, UUID> {
    // 유저별 영상 목록 조회 (최신순)
    List<Video> findAllByUserIdOrderByCreatedAtDesc(UUID userId);
}

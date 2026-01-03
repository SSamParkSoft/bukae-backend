package com.java.bukae.video.repository;

import com.java.bukae.video.entity.SocialChannel; // [수정] Import 변경
import com.java.bukae.video.entity.Video;
import com.java.bukae.video.entity.VideoPost;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface VideoPostRepository extends JpaRepository<VideoPost, Long> {

    /**
     * 1. 특정 비디오에 연결된 모든 업로드 게시물 조회
     * 사용처: 영상 상세 화면에서 "업로드된 채널 목록" 보여줄 때
     */
    List<VideoPost> findByVideoId(UUID videoId);

    /**
     * [수정] Platform -> Channel
     * Video 엔티티 객체 없이 ID로 바로 조회
     */
    Optional<VideoPost> findByVideoIdAndChannel(UUID videoId, SocialChannel channel);

    /**
     * 2. 특정 비디오가 특정 채널에 이미 올라갔는지 확인
     * 사용처: 중복 업로드 방지 로직
     * [수정] 메서드명: existsByVideoAndPlatform -> existsByVideoAndChannel
     */
    boolean existsByVideoAndChannel(Video video, SocialChannel channel);

    /**
     * 3. 특정 비디오의 특정 채널 게시물 정보 조회
     * 사용처: "이 영상의 유튜브 링크를 가져와라" 할 때
     * [수정] 메서드명: findByVideoAndPlatform -> findByVideoAndChannel
     */
    Optional<VideoPost> findByVideoAndChannel(Video video, SocialChannel channel);
}
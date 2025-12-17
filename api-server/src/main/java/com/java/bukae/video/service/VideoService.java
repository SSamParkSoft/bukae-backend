package com.java.bukae.video.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.*;
import com.java.bukae.video.repository.VideoCounterRepository;
import com.java.bukae.video.repository.VideoPostRepository;
import com.java.bukae.video.repository.VideoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 영상(Video) 도메인 관련 비즈니스 로직을 처리하는 서비스입니다.
 * <p>
 * 주요 기능:
 * <ul>
 * <li>영상 생성 결과 저장 및 메타데이터 관리</li>
 * <li>소셜 미디어 업로드 이력 관리</li>
 * <li>영상 조회/삭제 및 소유권 검증</li>
 * <li>영상 시퀀스(번호표) 발급 (동시성 제어 포함)</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VideoService {

    private final VideoRepository videoRepository;
    private final VideoCounterRepository videoCounterRepository;
    private final VideoPostRepository videoPostRepository;

    /**
     * 비동기 작업(영상 생성) 완료 후, 최종 결과를 DB에 저장합니다.
     * <p>
     * 주의: 시퀀스(Sequence)는 작업 요청 시점에 이미 발급받은 값을 사용하므로,
     * 이 메서드 내부에서는 카운터를 증가시키지 않습니다.
     *
     * @param userId       요청자 ID
     * @param studioJobId  연관된 스튜디오 작업 ID
     * @param fileUrl      최종 생성된 영상 파일 URL (CDN)
     * @param title        영상 제목
     * @param description  영상 설명
     * @param partnersLink 수익화 링크 (예: 쿠팡 파트너스)
     * @param platformType 영상 소스 플랫폼 타입
     * @param sequence     사전에 발급받은 영상 순서 번호
     */
    @Transactional
    public void saveVideoResult(UUID userId, UUID studioJobId,
                                String fileUrl, String title, String description,
                                String partnersLink, PlatformType platformType,
                                Long sequence) {

        Video video = Video.builder()
                .userId(userId)
                .studioJobId(studioJobId)
                .fileUrl(fileUrl)
                .partnersLink(partnersLink)
                .platformType(platformType)
                .title(title)
                .description(description)
                .sequence(sequence)
                .build();

        videoRepository.save(video);
        log.info("✅ 영상 데이터 저장 완료 - User: {}, JobID: {}, Seq: {}", userId, studioJobId, sequence);
    }

    /**
     * 영상이 특정 소셜 미디어 채널에 업로드되었음을 기록합니다.
     * <p>
     * 중복 업로드 기록을 방지하기 위해 존재 여부를 먼저 확인합니다.
     *
     * @param videoId 대상 영상 ID
     * @param channel 업로드된 소셜 채널 (YOUTUBE, INSTAGRAM 등)
     * @param postUrl 실제 업로드된 게시물 URL
     * @throws BusinessException 영상이 존재하지 않을 경우 발생
     */
    @Transactional
    public void addPostRecord(UUID videoId, SocialChannel channel, String postUrl) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        // [Validation] 중복 기록 방지
        if (videoPostRepository.existsByVideoAndChannel(video, channel)) {
            log.warn("⚠️ 중복 업로드 기록 감지 (Skip) - Channel: {}, VideoID: {}", channel, videoId);
            return;
        }

        VideoPost post = VideoPost.builder()
                .video(video)
                .channel(channel)
                .postUrl(postUrl)
                .build();

        videoPostRepository.save(post);
        log.info("✅ 플랫폼 업로드 이력 저장 - Channel: {}, URL: {}", channel, postUrl);
    }

    /**
     * 영상 상세 정보를 조회합니다.
     * <p>
     * <strong>보안 검증:</strong> 요청한 사용자가 해당 영상의 소유자인지 확인합니다.
     *
     * @param userId  요청자 ID
     * @param videoId 조회할 영상 ID
     * @return 영상 상세 응답 DTO
     * @throws BusinessException 영상이 없거나, 소유권이 없는 경우(ACCESS_DENIED) 발생
     */
    @Transactional(readOnly = true)
    public VideoResponse getVideo(UUID userId, UUID videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        // [Security] 부적절한 객체 참조 방지 - 소유권 검증
        if (!video.getUserId().equals(userId)) {
            log.warn("🚨 타인 영상 조회 시도 차단 - User: {}, TargetVideo: {}", userId, videoId);
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        return VideoResponse.from(video);
    }

    /**
     * 사용자가 보유한 모든 영상 목록을 조회합니다.
     *
     * @param userId 요청자 ID
     * @return 최신순으로 정렬된 영상 목록 DTO 리스트
     */
    @Transactional(readOnly = true)
    public List<VideoResponse> getMyVideos(UUID userId) {
        return videoRepository.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(VideoResponse::from)
                .collect(Collectors.toList());
    }

    /**
     * 영상을 삭제합니다.
     * <p>
     * <strong>보안 검증:</strong> 요청한 사용자가 해당 영상의 소유자인지 확인 후 삭제합니다.
     *
     * @param userId  요청자 ID
     * @param videoId 삭제할 영상 ID
     * @throws BusinessException 영상이 없거나, 소유권이 없는 경우 발생
     */
    @Transactional
    public void deleteVideo(UUID userId, UUID videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_NOT_FOUND));

        // [Security] 소유권 검증
        if (!video.getUserId().equals(userId)) {
            log.warn("🚨 타인 영상 삭제 시도 차단 - User: {}, TargetVideo: {}", userId, videoId);
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        videoRepository.delete(video);
        log.info("🗑️ 영상 삭제 완료 - User: {}, VideoID: {}", userId, videoId);
    }

    /**
     * 다음 영상 생성을 위한 고유 시퀀스 번호를 발급(예약)합니다.
     * <p>
     * <strong>동시성 제어:</strong>
     * 다수의 요청이 동시에 발생할 경우 중복 번호 발급을 막기 위해
     * {@code PESSIMISTIC_WRITE} 락을 사용하여 순차적으로 처리합니다.
     *
     * @param userId 요청자 ID
     * @return 발급된 시퀀스 번호 (1부터 시작)
     */
    @Transactional
    public Long reserveNextSequence(UUID userId) {
        // 1. [Lock] 유저별 카운터 조회 (없으면 초기값 0으로 생성)
        // 비관적 락을 통해 트랜잭션 종료 시까지 다른 요청의 접근을 대기시킴
        VideoCounter counter = videoCounterRepository.findByUserIdWithLock(userId)
                .orElseGet(() -> videoCounterRepository.save(
                        VideoCounter.builder()
                                .userId(userId)
                                .count(0L) // 초기값 0 -> increase() 후 1 반환
                                .build()
                ));

        // 2. [Atomic Operation] 카운트 증가
        counter.increase();

        log.info("🎫 영상 번호표 발급 - User: {}, AssignedSeq: {}", userId, counter.getCount());
        return counter.getCount();
    }
}
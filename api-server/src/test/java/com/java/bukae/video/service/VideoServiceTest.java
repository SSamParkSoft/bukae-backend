package com.java.bukae.video.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.SocialChannel;
import com.java.bukae.video.entity.Video;
import com.java.bukae.video.entity.VideoCounter;
import com.java.bukae.video.repository.VideoCounterRepository;
import com.java.bukae.video.repository.VideoPostRepository;
import com.java.bukae.video.repository.VideoRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * <h2>VideoService 단위 테스트</h2>
 * <p>
 * 영상(Video) 도메인의 핵심 로직을 검증합니다.
 * 주요 검증 항목:
 * <ul>
 * <li><b>보안(Security)</b>: 영상 조회 및 삭제 시 소유권(Ownership) 검증</li>
 * <li><b>데이터 무결성</b>: 영상 정보 저장 매핑 및 중복 업로드 방지</li>
 * <li><b>동시성 제어</b>: 비관적 락을 이용한 시퀀스 번호 발급 로직</li>
 * </ul>
 * </p>
 */
@ExtendWith(MockitoExtension.class)
class VideoServiceTest {

    @Mock
    private VideoRepository videoRepository;
    @Mock
    private VideoCounterRepository videoCounterRepository;
    @Mock
    private VideoPostRepository videoPostRepository;

    @InjectMocks
    private VideoService videoService;

    @Nested
    @DisplayName("Video Access Control Tests")
    class AccessControlTest {

        @Test
        @DisplayName("getVideo_shouldReturn_whenOwnerMatches: 소유자가 일치하면 정상적으로 데이터를 반환한다")
        void getVideo_shouldReturn_whenOwnerMatches() {
            // given
            UUID userId = UUID.randomUUID();
            UUID videoId = UUID.randomUUID();
            Video video = Video.builder().userId(userId).title("My Video").build();

            given(videoRepository.findById(videoId)).willReturn(Optional.of(video));

            // when
            VideoResponse response = videoService.getVideo(userId, videoId);

            // then
            assertThat(response.title()).isEqualTo("My Video");
        }

        @Test
        @DisplayName("getVideo_shouldThrow_whenOwnerMismatch: 타인의 영상을 조회를 시도하면 예외(ACCESS_DENIED)를 던진다")
        void getVideo_shouldThrow_whenOwnerMismatch() {
            // given
            UUID ownerId = UUID.randomUUID();
            UUID attackerId = UUID.randomUUID();
            UUID videoId = UUID.randomUUID();
            Video video = Video.builder().userId(ownerId).build();

            given(videoRepository.findById(videoId)).willReturn(Optional.of(video));

            // when & then
            assertThatThrownBy(() -> videoService.getVideo(attackerId, videoId))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.ACCESS_DENIED);
        }

        @Test
        @DisplayName("deleteVideo_shouldThrow_whenOwnerMismatch: 타인의 영상 삭제 시도 시 예외를 던지고 삭제 로직이 실행되지 않는다")
        void deleteVideo_shouldThrow_whenOwnerMismatch() {
            // given
            UUID ownerId = UUID.randomUUID();
            UUID attackerId = UUID.randomUUID();
            UUID videoId = UUID.randomUUID();
            Video video = Video.builder().userId(ownerId).build();

            given(videoRepository.findById(videoId)).willReturn(Optional.of(video));

            // when & then
            assertThatThrownBy(() -> videoService.deleteVideo(attackerId, videoId))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.ACCESS_DENIED);

            verify(videoRepository, never()).delete(any(Video.class));
        }

        @Test
        @DisplayName("getVideo_shouldThrow_whenNotFound: 존재하지 않는 영상 조회 시 예외(VIDEO_NOT_FOUND)를 던진다")
        void getVideo_shouldThrow_whenNotFound() {
            // given
            UUID userId = UUID.randomUUID();
            UUID videoId = UUID.randomUUID();

            given(videoRepository.findById(videoId)).willReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> videoService.getVideo(userId, videoId))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.VIDEO_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("Logic & Integrity Tests")
    class LogicIntegrityTest {

        @Test
        @DisplayName("addPostRecord_shouldSkip_whenAlreadyExists: 외부 플랫폼 업로드 이력이 이미 존재하면 저장을 건너뛴다")
        void addPostRecord_shouldSkip_whenAlreadyExists() {
            // given
            UUID videoId = UUID.randomUUID();
            Video video = Video.builder().build();
            SocialChannel channel = SocialChannel.YOUTUBE;

            given(videoRepository.findById(videoId)).willReturn(Optional.of(video));
            given(videoPostRepository.existsByVideoAndChannel(video, channel)).willReturn(true);

            // when
            videoService.addPostRecord(videoId, channel, "https://new-url.com");

            // then
            assertThat(video.getPosts()).isEmpty();
        }

        @Test
        @DisplayName("addPostRecord_shouldSave_whenNew: 새로운 업로드 이력이면 저장한다")
        void addPostRecord_shouldSave_whenNew() {
            // given
            UUID videoId = UUID.randomUUID();
            Video video = Video.builder().build();
            SocialChannel channel = SocialChannel.INSTAGRAM;
            String postUrl = "https://insta.com/p/123";

            given(videoRepository.findById(videoId)).willReturn(Optional.of(video));
            given(videoPostRepository.existsByVideoAndChannel(video, channel)).willReturn(false);

            // when
            videoService.addPostRecord(videoId, channel, postUrl);

            // then
            assertThat(video.getPosts()).hasSize(1);
            assertThat(video.getPosts().get(0).getPostUrl()).isEqualTo(postUrl);
        }

        @Test
        @DisplayName("reserveNextSequence_shouldIncrease_whenExists: 기존 카운터가 존재하면 1 증가시킨 값을 반환한다")
        void reserveNextSequence_shouldIncrease_whenExists() {
            // given
            UUID userId = UUID.randomUUID();
            VideoCounter counter = VideoCounter.builder().userId(userId).count(10L).build();

            given(videoCounterRepository.findByUserId(userId)).willReturn(Optional.of(counter));
            given(videoCounterRepository.findByUserIdWithLock(userId)).willReturn(Optional.of(counter));

            // when
            Long seq = videoService.reserveNextSequence(userId);

            // then
            assertThat(seq).isEqualTo(11L);
            assertThat(counter.getCount()).isEqualTo(11L);
        }

        @Test
        @DisplayName("reserveNextSequence_shouldCreate_whenNotExists: 카운터가 없으면 새로 생성하여 1을 반환한다")
        void reserveNextSequence_shouldCreate_whenNotExists() {
            // given
            UUID userId = UUID.randomUUID();

            given(videoCounterRepository.findByUserId(userId)).willReturn(Optional.empty());
            given(videoCounterRepository.save(any(VideoCounter.class))).willAnswer(inv -> inv.getArgument(0));

            VideoCounter newCounter = VideoCounter.builder().userId(userId).count(0L).build();
            given(videoCounterRepository.findByUserIdWithLock(userId)).willReturn(Optional.of(newCounter));

            // when
            Long seq = videoService.reserveNextSequence(userId);

            // then
            assertThat(seq).isEqualTo(1L);
        }

        @Test
        @DisplayName("saveVideoResult_shouldMapFieldsCorrectly: 영상 결과 저장 시 모든 필드가 올바르게 매핑된다")
        void saveVideoResult_shouldMapFieldsCorrectly() {
            // given
            UUID userId = UUID.randomUUID();
            UUID jobId = UUID.randomUUID();
            String url = "https://cdn.com/video.mp4";

            // when
            videoService.saveVideoResult(
                    userId, jobId, url, "Title",
                    "Desc", "Link", PlatformType.COUPANG, 1L);

            // then
            verify(videoRepository).save(argThat(video -> video.getUserId().equals(userId) &&
                    video.getStudioJobId().equals(jobId) &&
                    video.getFileUrl().equals(url) &&
                    video.getTitle().equals("Title") &&
                    video.getSequence() == 1L));
        }

        @Test
        @DisplayName("getMyVideos_shouldReturnList: 유저의 영상 목록을 조회한다")
        void getMyVideos_shouldReturnList() {
            // given
            UUID userId = UUID.randomUUID();
            Video v1 = Video.builder().userId(userId).title("V1").build();
            Video v2 = Video.builder().userId(userId).title("V2").build();

            given(videoRepository.findAllByUserIdOrderByCreatedAtDesc(userId))
                    .willReturn(List.of(v1, v2));

            // when
            List<VideoResponse> results = videoService.getMyVideos(userId);

            // then
            assertThat(results).hasSize(2)
                    .extracting(VideoResponse::title)
                    .containsExactly("V1", "V2");
        }
    }
}

package com.java.bukae.youtube.service;

import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.auth.oauth2.TokenResponse;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.InputStreamContent;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.youtube.YouTube;
import com.google.api.services.youtube.model.*;
import com.java.bukae.exception.ResourceNotFoundException;
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.entity.SocialPlatform;
import com.java.bukae.video.entity.VideoPost;
import com.java.bukae.video.repository.VideoPostRepository;
import com.java.bukae.video.service.VideoService;
import com.java.bukae.youtube.dto.YouTubeStatsResponse;
import com.java.bukae.youtube.entity.YouTubeCredential;
import com.java.bukae.youtube.repository.YouTubeCredentialRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class YouTubeService {

    private final YouTubeCredentialRepository credentialRepository;
    private final VideoService videoService;
    private final VideoPostRepository videoPostRepository;

    @Value("${google.client.id}")
    private String clientId;

    @Value("${google.client.secret}")
    private String clientSecret;

    @Value("${google.redirect.uri}")
    private String redirectUri;

    private static final JsonFactory JSON_FACTORY = GsonFactory.getDefaultInstance();
    private static final List<String> SCOPES = List.of(
            "https://www.googleapis.com/auth/youtube.upload",
            "https://www.googleapis.com/auth/youtube.readonly"
    );

    // ================= [1. 인증 관련] =================

    public String getAuthorizationUrl() throws Exception {
        return getFlow().newAuthorizationUrl()
                .setRedirectUri(redirectUri)
                .setAccessType("offline")
                .setApprovalPrompt("force")
                .build();
    }

    @Transactional
    public void exchangeAndSaveToken(String code, UUID userId) throws Exception {
        TokenResponse response = getFlow().newTokenRequest(code).setRedirectUri(redirectUri).execute();

        if (response.getRefreshToken() != null) {
            YouTubeCredential credential = credentialRepository.findByUserId(userId)
                    .orElse(YouTubeCredential.builder().userId(userId).build());
            credential.updateRefreshToken(response.getRefreshToken());
            credentialRepository.save(credential);
            log.info("유튜브 토큰 저장 완료: {}", userId);
        }
    }

    // ================= [2. 업로드 관련] =================

    @Transactional
    public String uploadVideoToYouTube(UUID userId, UUID videoId) throws Exception {
        // 1. 영상 정보 가져오기
        VideoResponse videoInfo = videoService.getVideoById(videoId);

        // 2. 유튜브 클라이언트 준비
        YouTube youtube = buildYouTubeClient(userId);

        // 3. 메타데이터 설정
        Video video = new Video();
        VideoSnippet snippet = new VideoSnippet();
        snippet.setTitle(videoInfo.title());

        // [개선] 설명 조립 (Null 체크)
        StringBuilder descBuilder = new StringBuilder();
        if (videoInfo.description() != null) {
            descBuilder.append(videoInfo.description());
        }
        if (videoInfo.partnersLink() != null && !videoInfo.partnersLink().isBlank()) {
            descBuilder.append("\n\n🔗 구매 링크: ").append(videoInfo.partnersLink());
        }
        snippet.setDescription(descBuilder.toString());

        snippet.setTags(List.of("Shorts", "AI", "Review"));
        video.setSnippet(snippet);

        VideoStatus status = new VideoStatus();
        status.setPrivacyStatus("private"); // 기본 비공개
        video.setStatus(status);

        // 4. 파일 스트리밍
        InputStreamContent mediaContent = new InputStreamContent(
                "video/mp4",
                new URL(videoInfo.fileUrl()).openStream()
        );

        // 5. 업로드 실행
        YouTube.Videos.Insert request = youtube.videos()
                .insert(Collections.singletonList("snippet,status"), video, mediaContent);
        Video response = request.execute();

        String youtubeVideoId = response.getId();
        String youtubeUrl = "https://www.youtube.com/shorts/" + youtubeVideoId;

        // 6. DB 기록
        videoService.addPostRecord(videoId, SocialPlatform.YOUTUBE, youtubeUrl);

        log.info("유튜브 업로드 성공! VideoID: {}", youtubeVideoId);
        return youtubeUrl;
    }

    // ================= [3. 통계 조회 관련] =================

    @Transactional(readOnly = true)
    public YouTubeStatsResponse getVideoStats(UUID videoId) throws Exception {
        // 1. [개선] VideoPost 조회 시 가짜 엔티티 대신 ID로 바로 조회
        VideoPost post = videoPostRepository.findByVideoIdAndPlatform(videoId, SocialPlatform.YOUTUBE)
                .orElseThrow(() -> new ResourceNotFoundException("유튜브에 업로드되지 않은 영상입니다."));

        // 2. URL 파싱
        String youtubeVideoId = extractVideoIdFromUrl(post.getPostUrl());

        // 3. 업로더(유저) ID 조회
        UUID userId = videoService.getVideoById(videoId).userId();

        // 4. API 호출
        YouTube youtube = buildYouTubeClient(userId);

        VideoListResponse response = youtube.videos().list(Collections.singletonList("statistics"))
                .setId(Collections.singletonList(youtubeVideoId))
                .execute();

        if (response.getItems().isEmpty()) {
            throw new ResourceNotFoundException("유튜브에서 영상을 찾을 수 없습니다.");
        }

        VideoStatistics stats = response.getItems().get(0).getStatistics();

        return new YouTubeStatsResponse(
                stats.getViewCount(),
                stats.getLikeCount(),
                stats.getCommentCount()
        );
    }

    // ================= [Helpers] =================

    private YouTube buildYouTubeClient(UUID userId) throws Exception {
        YouTubeCredential userCred = credentialRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("유튜브 연동이 필요합니다."));

        Credential credential = getFlow().createAndStoreCredential(
                new TokenResponse().setRefreshToken(userCred.getRefreshToken()),
                userId.toString()
        );

        return new YouTube.Builder(GoogleNetHttpTransport.newTrustedTransport(), JSON_FACTORY, credential)
                .setApplicationName("Bukae-Service")
                .build();
    }

    private GoogleAuthorizationCodeFlow getFlow() throws Exception {
        NetHttpTransport httpTransport = GoogleNetHttpTransport.newTrustedTransport();
        GoogleClientSecrets.Details details = new GoogleClientSecrets.Details();
        details.setClientId(clientId);
        details.setClientSecret(clientSecret);

        return new GoogleAuthorizationCodeFlow.Builder(
                httpTransport, JSON_FACTORY,
                new GoogleClientSecrets().setInstalled(details), SCOPES)
                .setAccessType("offline")
                .build();
    }

    private String extractVideoIdFromUrl(String url) {
        // [개선] URL 뒤에 파라미터(?feature=share 등)가 있을 경우 제거
        // "https://www.youtube.com/shorts/VIDEO_ID?feature=share" -> "VIDEO_ID"

        String cleanUrl = url;
        int queryParamIndex = url.indexOf("?");
        if (queryParamIndex != -1) {
            cleanUrl = url.substring(0, queryParamIndex);
        }

        if (cleanUrl.endsWith("/")) {
            cleanUrl = cleanUrl.substring(0, cleanUrl.length() - 1);
        }

        return cleanUrl.substring(cleanUrl.lastIndexOf("/") + 1);
    }
}
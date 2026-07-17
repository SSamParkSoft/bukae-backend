package com.java.bukae.project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceCaptureUrlHydratorTest {

    private static final String SUPABASE_URL = "https://supabase.example.test";
    private static final String BUCKET = "bukae-project-artifacts";
    private static final UUID PROJECT_ID = UUID.fromString("3e6e93cc-3593-42ee-a4e3-1d06e7f6336d");
    private static final UUID GENERATION_REQUEST_ID = UUID.fromString("2d5ce9dc-2f5e-4a6c-979f-112e5cb23f34");
    private static final String IMAGE_PATH = "projects/" + PROJECT_ID
            + "/generations/" + GENERATION_REQUEST_ID
            + "/reference-captures/scene-002-01.webp";

    @Mock
    private ProjectStorageAssetService projectStorageAssetService;

    private ReferenceCaptureUrlHydrator hydrator() {
        return new ReferenceCaptureUrlHydrator(
                projectStorageAssetService,
                new ReferenceCaptureUrlPathResolver(SUPABASE_URL, BUCKET)
        );
    }

    @Test
    @DisplayName("reference_captures image_path가 소유 prefix이면 fresh signed image_url을 주입해야 한다")
    void hydrateReferenceCaptureUrls_shouldSignOwnedImagePath() {
        given(projectStorageAssetService.createSignedAssetUrl(IMAGE_PATH))
                .willReturn("https://storage.test/fresh-signed-url");

        Map<String, Object> hydrated = hydrator().hydrateReferenceCaptureUrls(
                payload(Map.of(
                        "image_path", IMAGE_PATH,
                        "image_url", "https://expired.test/old",
                        "timestamp_sec", 2.0,
                        "label", "00:02",
                        "reason", "대표 장면"
                )),
                PROJECT_ID,
                GENERATION_REQUEST_ID
        );

        Map<String, Object> capture = firstCapture(hydrated);
        assertThat(capture)
                .containsEntry("image_path", IMAGE_PATH)
                .containsEntry("image_url", "https://storage.test/fresh-signed-url")
                .containsEntry("reason", "대표 장면");
    }

    @Test
    @DisplayName("image_path가 없는 legacy signed URL은 정확한 owned path로 재서명해야 한다")
    void hydrateReferenceCaptureUrls_shouldRecoverLegacySignedUrl() {
        String expiredUrl = SUPABASE_URL + "/storage/v1/object/sign/" + BUCKET + "/" + IMAGE_PATH + "?token=expired";
        given(projectStorageAssetService.createSignedAssetUrl(IMAGE_PATH))
                .willReturn("https://storage.test/fresh-signed-url");

        Map<String, Object> hydrated = hydrator().hydrateReferenceCaptureUrls(
                payload(Map.of("image_url", expiredUrl, "timestamp_sec", 2.0)),
                PROJECT_ID,
                GENERATION_REQUEST_ID
        );

        assertThat(firstCapture(hydrated))
                .containsEntry("image_path", IMAGE_PATH)
                .containsEntry("image_url", "https://storage.test/fresh-signed-url")
                .containsEntry("timestamp_sec", 2.0);
    }

    @Test
    @DisplayName("다른 project/generation path는 서명하지 않고 image_url을 제거해야 한다")
    void hydrateReferenceCaptureUrls_shouldRejectForeignImagePath() {
        String foreignPath = "projects/" + UUID.randomUUID()
                + "/generations/" + GENERATION_REQUEST_ID
                + "/reference-captures/scene-002-01.webp";

        Map<String, Object> hydrated = hydrator().hydrateReferenceCaptureUrls(
                payload(Map.of("image_path", foreignPath, "image_url", "https://expired.test/old", "reason", "keep")),
                PROJECT_ID,
                GENERATION_REQUEST_ID
        );

        assertThat(firstCapture(hydrated))
                .doesNotContainKey("image_url")
                .containsEntry("reason", "keep");
        verify(projectStorageAssetService, never()).createSignedAssetUrl(foreignPath);
    }

    @Test
    @DisplayName("signer가 blank를 반환하면 stale image_url을 제거하고 capture 설명 필드는 보존해야 한다")
    void hydrateReferenceCaptureUrls_shouldRemoveStaleUrlWhenSignerReturnsBlank() {
        given(projectStorageAssetService.createSignedAssetUrl(IMAGE_PATH)).willReturn("  ");

        Map<String, Object> hydrated = hydrator().hydrateReferenceCaptureUrls(
                payload(Map.of(
                        "image_path", IMAGE_PATH,
                        "image_url", "https://expired.test/old",
                        "timestamp_sec", 2.0,
                        "label", "00:02",
                        "reason", "대표 장면"
                )),
                PROJECT_ID,
                GENERATION_REQUEST_ID
        );

        assertThat(firstCapture(hydrated))
                .doesNotContainKey("image_url")
                .containsEntry("timestamp_sec", 2.0)
                .containsEntry("label", "00:02")
                .containsEntry("reason", "대표 장면");
    }

    @Test
    @DisplayName("legacy resolver가 거부하면 stale URL을 반환하지 않아야 한다")
    void hydrateReferenceCaptureUrls_shouldRemoveUnrecoverableUrl() {
        Map<String, Object> hydrated = hydrator().hydrateReferenceCaptureUrls(
                payload(Map.of(
                        "image_url", "https://other.example.test/storage/v1/object/sign/" + BUCKET + "/" + IMAGE_PATH,
                        "timestamp_sec", 2.0,
                        "label", "00:02",
                        "reason", "대표 장면"
                )),
                PROJECT_ID,
                GENERATION_REQUEST_ID
        );

        assertThat(firstCapture(hydrated))
                .doesNotContainKey("image_url")
                .containsEntry("timestamp_sec", 2.0)
                .containsEntry("label", "00:02")
                .containsEntry("reason", "대표 장면");
        verify(projectStorageAssetService, never()).createSignedAssetUrl(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    @DisplayName("same-bucket legacy URL이어도 foreign project path는 서명하지 않아야 한다")
    void hydrateReferenceCaptureUrls_shouldRejectForeignLegacyUrlInSameBucket() {
        String foreignPath = "projects/" + UUID.randomUUID()
                + "/generations/" + GENERATION_REQUEST_ID
                + "/reference-captures/scene-002-01.webp";
        String foreignUrl = SUPABASE_URL + "/storage/v1/object/sign/" + BUCKET + "/" + foreignPath + "?token=expired";

        Map<String, Object> hydrated = hydrator().hydrateReferenceCaptureUrls(
                payload(Map.of("image_url", foreignUrl, "label", "foreign")),
                PROJECT_ID,
                GENERATION_REQUEST_ID
        );

        assertThat(firstCapture(hydrated)).doesNotContainKey("image_url").containsEntry("label", "foreign");
        verify(projectStorageAssetService, never()).createSignedAssetUrl(foreignPath);
    }

    @Test
    @DisplayName("혼합 capture는 실패한 항목 때문에 다른 항목을 버리지 않아야 한다")
    void hydrateReferenceCaptureUrls_shouldKeepOtherCapturesWhenOneFails() {
        given(projectStorageAssetService.createSignedAssetUrl(IMAGE_PATH))
                .willReturn("https://storage.test/fresh-signed-url");
        Map<String, Object> payload = Map.of(
                "reference_captures", List.of(
                        Map.of("image_path", IMAGE_PATH, "image_url", "expired"),
                        Map.of("image_url", "https://other.example.test/expired", "label", "second")
                )
        );

        Map<String, Object> hydrated = hydrator().hydrateReferenceCaptureUrls(
                payload,
                PROJECT_ID,
                GENERATION_REQUEST_ID
        );

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> captures = (List<Map<String, Object>>) hydrated.get("reference_captures");
        assertThat(captures).hasSize(2);
        assertThat(captures.get(0)).containsEntry("image_url", "https://storage.test/fresh-signed-url");
        assertThat(captures.get(1)).doesNotContainKey("image_url").containsEntry("label", "second");
    }

    private static Map<String, Object> payload(Map<String, Object> capture) {
        return Map.of(
                "guideContent", Map.of(
                        "filming_guide", Map.of(
                                "scenes", List.of(Map.of("reference_captures", List.of(capture)))
                        )
                )
        );
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstCapture(Map<String, Object> hydrated) {
        Map<String, Object> guideContent = (Map<String, Object>) hydrated.get("guideContent");
        Map<String, Object> filmingGuide = (Map<String, Object>) guideContent.get("filming_guide");
        List<Map<String, Object>> scenes = (List<Map<String, Object>>) filmingGuide.get("scenes");
        return ((List<Map<String, Object>>) scenes.get(0).get("reference_captures")).get(0);
    }
}

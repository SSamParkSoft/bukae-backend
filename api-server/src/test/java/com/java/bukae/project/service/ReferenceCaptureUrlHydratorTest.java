package com.java.bukae.project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class ReferenceCaptureUrlHydratorTest {

    @Mock
    private ProjectStorageAssetService projectStorageAssetService;

    @Test
    @DisplayName("reference_captures image_path가 있으면 fresh signed image_url을 주입해야 한다")
    void hydrateReferenceCaptureUrls_shouldSignImagePath() {
        ReferenceCaptureUrlHydrator hydrator = new ReferenceCaptureUrlHydrator(projectStorageAssetService);
        String imagePath = "projects/project-1/generations/generation-1/reference-captures/scene-001-01.webp";
        given(projectStorageAssetService.createSignedAssetUrl(imagePath))
                .willReturn("https://storage.test/fresh-signed-url");

        Map<String, Object> payload = Map.of(
                "guideContent", Map.of(
                        "filming_guide", Map.of(
                                "scenes", List.of(Map.of(
                                        "reference_captures", List.of(Map.of(
                                                "image_path", imagePath,
                                                "image_url", "https://expired.test/old",
                                                "timestamp_sec", 2.0,
                                                "label", "00:02",
                                                "reason", "대표 장면"
                                        ))
                                ))
                        )
                )
        );

        Map<String, Object> hydrated = hydrator.hydrateReferenceCaptureUrls(payload);

        @SuppressWarnings("unchecked")
        Map<String, Object> guideContent = (Map<String, Object>) hydrated.get("guideContent");
        @SuppressWarnings("unchecked")
        Map<String, Object> filmingGuide = (Map<String, Object>) guideContent.get("filming_guide");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> scenes = (List<Map<String, Object>>) filmingGuide.get("scenes");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> captures = (List<Map<String, Object>>) scenes.get(0).get("reference_captures");

        assertThat(captures.get(0))
                .containsEntry("image_path", imagePath)
                .containsEntry("image_url", "https://storage.test/fresh-signed-url")
                .containsEntry("reason", "대표 장면");
    }

    @Test
    @DisplayName("image_path가 없으면 기존 image_url을 유지해야 한다")
    void hydrateReferenceCaptureUrls_shouldKeepExistingUrlWhenPathMissing() {
        ReferenceCaptureUrlHydrator hydrator = new ReferenceCaptureUrlHydrator(projectStorageAssetService);
        Map<String, Object> payload = Map.of(
                "reference_captures", List.of(Map.of(
                        "image_url", "https://storage.test/existing",
                        "timestamp_sec", 2.0
                ))
        );

        Map<String, Object> hydrated = hydrator.hydrateReferenceCaptureUrls(payload);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> captures = (List<Map<String, Object>>) hydrated.get("reference_captures");
        assertThat(captures.get(0)).containsEntry("image_url", "https://storage.test/existing");
    }
}

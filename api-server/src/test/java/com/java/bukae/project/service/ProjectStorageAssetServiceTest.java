package com.java.bukae.project.service;

import com.java.bukae.project.repository.ProjectRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class ProjectStorageAssetServiceTest {

    @Mock private ProjectRepository projectRepository;
    @Mock private RestTemplate restTemplate;

    @Test
    void canonicalCleanup_deletes201ObjectsIn100PathBatches() {
        ProjectStorageAssetService service = new ProjectStorageAssetService(projectRepository, restTemplate);
        ReflectionTestUtils.setField(service, "supabaseUrl", "https://storage.example.test");
        ReflectionTestUtils.setField(service, "supabaseServiceKey", "secret");
        ReflectionTestUtils.setField(service, "bucket", "bukae-project-artifacts");

        List<Map<String, Object>> objects = new ArrayList<>();
        AtomicInteger listCalls = new AtomicInteger();
        for (int i = 0; i < 201; i++) {
            objects.add(Map.of("name", "object-" + i + ".webp", "id", UUID.randomUUID().toString(),
                    "metadata", Map.of("size", 1, "mimetype", "image/webp")));
        }
        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class),
                any(ParameterizedTypeReference.class)))
                .thenAnswer(invocation -> {
                    String url = invocation.getArgument(0);
                    if (url.contains("/object/sign/")) {
                        return ResponseEntity.ok(Map.of("signedURL", "https://signed.example.test/object"));
                    }
                    return listCalls.getAndIncrement() == 0
                            ? ResponseEntity.ok(objects)
                            : ResponseEntity.ok(List.of());
                });
        when(restTemplate.exchange(anyString(), eq(HttpMethod.DELETE), any(HttpEntity.class),
                any(ParameterizedTypeReference.class)))
                .thenReturn(ResponseEntity.ok(List.of()));

        service.deleteCanonicalProjectAssets(UUID.randomUUID(), UUID.randomUUID());

        verify(restTemplate, times(3)).exchange(anyString(), eq(HttpMethod.DELETE), any(HttpEntity.class),
                any(ParameterizedTypeReference.class));
    }
}

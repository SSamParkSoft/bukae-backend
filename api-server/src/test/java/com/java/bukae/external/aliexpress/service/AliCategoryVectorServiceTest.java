package com.java.bukae.external.aliexpress.service;

import com.java.bukae.config.GeminiConfig;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import com.java.bukae.external.gemini.service.GeminiShoppingClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AliCategoryVectorServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void loadVectors_usesFileCacheWhenModelAndCategoryIdsMatch() throws Exception {
        AliCategoryRepository repository = mock(AliCategoryRepository.class);
        GeminiShoppingClient geminiShoppingClient = mock(GeminiShoppingClient.class);
        AliCategoryVectorService service = newService(repository, geminiShoppingClient);
        Path cachePath = tempDir.resolve("ali-category-vectors.json");
        ReflectionTestUtils.setField(service, "vectorCachePath", cachePath.toString());

        AliCategory shoes = category(101L, "Shoes");
        shoes.setEmbeddingModelId(GeminiConfig.EMBEDDING_MODEL_ID);
        shoes.setVectorJson("[0.1,0.2,0.3]");
        AliCategory bags = category(102L, "Bags");
        bags.setEmbeddingModelId(GeminiConfig.EMBEDDING_MODEL_ID);
        bags.setVectorJson("[0.4,0.5,0.6]");
        List<AliCategory> categories = List.of(shoes, bags);

        service.loadVectors(categories);
        Map<?, ?> firstLoad = (Map<?, ?>) ReflectionTestUtils.getField(service, "vectorStore");
        assertThat(firstLoad).hasSize(2);

        AliCategoryVectorService secondService = newService(repository, geminiShoppingClient);
        ReflectionTestUtils.setField(secondService, "vectorCachePath", cachePath.toString());
        clearInvocations(repository, geminiShoppingClient);
        secondService.loadVectors(categories);

        Map<?, ?> vectorStore = (Map<?, ?>) ReflectionTestUtils.getField(secondService, "vectorStore");
        assertThat(vectorStore).hasSize(2);
        verifyNoInteractions(geminiShoppingClient);
        verify(repository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void loadVectors_writesFileCacheAfterDbVectorLoad() throws Exception {
        AliCategoryRepository repository = mock(AliCategoryRepository.class);
        GeminiShoppingClient geminiShoppingClient = mock(GeminiShoppingClient.class);
        AliCategoryVectorService service = newService(repository, geminiShoppingClient);
        Path cachePath = tempDir.resolve("nested").resolve("ali-category-vectors.json");
        ReflectionTestUtils.setField(service, "vectorCachePath", cachePath.toString());

        AliCategory category = category(201L, "Robot Vacuum");
        category.setEmbeddingModelId(GeminiConfig.EMBEDDING_MODEL_ID);
        category.setVectorJson("[0.7,0.8,0.9]");

        service.loadVectors(List.of(category));

        assertThat(cachePath).exists();
        String json = Files.readString(cachePath);
        assertThat(json).contains("\"embeddingModelId\" : \"gemini-embedding-001\"");
        assertThat(json).contains("\"categoryFingerprint\"");
        assertThat(json).contains("\"201\"");
        verifyNoInteractions(geminiShoppingClient);
        verify(repository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    private AliCategoryVectorService newService(
            AliCategoryRepository repository,
            GeminiShoppingClient geminiShoppingClient) {
        return new AliCategoryVectorService(
                repository,
                geminiShoppingClient,
                mock(GeminiProcessor.class));
    }

    private AliCategory category(Long id, String name) {
        return new AliCategory(id, name, 0L, true);
    }
}

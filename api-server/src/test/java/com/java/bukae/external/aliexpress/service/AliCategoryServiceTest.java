package com.java.bukae.external.aliexpress.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AliCategoryServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void init_usesFileCacheBeforeDatabaseLookup() throws Exception {
        AliCategorySyncService syncService = mock(AliCategorySyncService.class);
        AliCategoryMetadataService metadataService = mock(AliCategoryMetadataService.class);
        AliCategoryVectorService vectorService = mock(AliCategoryVectorService.class);
        AliCategoryVectorAsyncLoader asyncLoader = mock(AliCategoryVectorAsyncLoader.class);
        AliCategoryRepository repository = mock(AliCategoryRepository.class);

        AliCategoryService service = new AliCategoryService(
                syncService,
                metadataService,
                vectorService,
                asyncLoader,
                repository,
                new ObjectMapper());

        Path cachePath = tempDir.resolve("ali-categories.json");
        Files.writeString(
                cachePath,
                """
                        {
                          "schemaVersion": 1,
                          "categoryCount": 1,
                          "generatedAtEpochMillis": 1710000000000,
                          "categories": [
                            {
                              "categoryId": 101,
                              "categoryName": "Robot Vacuums",
                              "categoryNameKo": "로봇청소기",
                              "parentCategoryId": 0,
                              "isLeaf": true,
                              "descriptionKo": "로봇청소기 카테고리",
                              "examplesKo": "로봇청소기, 물걸레 로봇청소기",
                              "vectorJson": "[0.1,0.2]",
                              "embeddingModelId": "gemini-embedding-001"
                            }
                          ]
                        }
                        """);
        ReflectionTestUtils.setField(service, "categoryCachePath", cachePath.toString());

        service.init();

        verify(repository, never()).count();
        verify(repository, never()).findAll();

        @SuppressWarnings("unchecked")
        List<AliCategory> cached = (List<AliCategory>) ReflectionTestUtils.getField(service, "allCategoryCache");
        assertThat(cached).hasSize(1);
        assertThat(cached.get(0).getCategoryNameKo()).isEqualTo("로봇청소기");

        ArgumentCaptor<List<AliCategory>> categoriesCaptor = ArgumentCaptor.forClass(List.class);
        verify(asyncLoader).loadVectorsAsync(categoriesCaptor.capture());
        assertThat(categoriesCaptor.getValue()).hasSize(1);
    }

    @Test
    void refreshLocalCache_writesCategorySnapshotFileAfterDatabaseLoad() throws Exception {
        AliCategorySyncService syncService = mock(AliCategorySyncService.class);
        AliCategoryMetadataService metadataService = mock(AliCategoryMetadataService.class);
        AliCategoryVectorService vectorService = mock(AliCategoryVectorService.class);
        AliCategoryVectorAsyncLoader asyncLoader = mock(AliCategoryVectorAsyncLoader.class);
        AliCategoryRepository repository = mock(AliCategoryRepository.class);

        AliCategoryService service = new AliCategoryService(
                syncService,
                metadataService,
                vectorService,
                asyncLoader,
                repository,
                new ObjectMapper());

        Path cachePath = tempDir.resolve("nested").resolve("ali-categories.json");
        ReflectionTestUtils.setField(service, "categoryCachePath", cachePath.toString());

        AliCategory category = new AliCategory(301L, "Shoes", 0L, true);
        category.setCategoryNameKo("신발");
        category.setDescriptionKo("신발 카테고리");
        when(repository.findAll()).thenReturn(List.of(category));

        service.refreshLocalCache();

        assertThat(cachePath).exists();
        String json = Files.readString(cachePath);
        assertThat(json).contains("\"schemaVersion\" : 1");
        assertThat(json).contains("\"categoryName\" : \"Shoes\"");
        assertThat(json).contains("\"categoryNameKo\" : \"신발\"");
        verify(repository).findAll();
        verify(asyncLoader, never()).loadVectorsAsync(anyList());
    }

    @Test
    void init_failsFastWhenCacheFileExistsButIsInvalid() throws Exception {
        AliCategorySyncService syncService = mock(AliCategorySyncService.class);
        AliCategoryMetadataService metadataService = mock(AliCategoryMetadataService.class);
        AliCategoryVectorService vectorService = mock(AliCategoryVectorService.class);
        AliCategoryVectorAsyncLoader asyncLoader = mock(AliCategoryVectorAsyncLoader.class);
        AliCategoryRepository repository = mock(AliCategoryRepository.class);

        AliCategoryService service = new AliCategoryService(
                syncService,
                metadataService,
                vectorService,
                asyncLoader,
                repository,
                new ObjectMapper());

        Path cachePath = tempDir.resolve("ali-categories.json");
        Files.writeString(cachePath, "{ invalid json");
        ReflectionTestUtils.setField(service, "categoryCachePath", cachePath.toString());

        assertThatThrownBy(service::init)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB fallback 없이 중단합니다");

        verify(repository, never()).count();
        verify(repository, never()).findAll();
        verify(asyncLoader, never()).loadVectorsAsync(anyList());
    }
}

package com.java.bukae.external.aliexpress.service;

import com.java.bukae.external.aliexpress.entity.AliCategory;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AliCategoryVectorAsyncLoader {

    private final AliCategoryVectorService aliCategoryVectorService;

    @Async("apiExecutor")
    public void loadVectorsAsync(List<AliCategory> allCategories) {
        aliCategoryVectorService.loadVectors(allCategories);
    }
}

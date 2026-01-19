package com.java.bukae.external.gemini.strategy;

import com.java.bukae.product.dto.SearchIntent;

public interface ShoppingStrategy {
    ShoppingPlatform getPlatform();

    SearchIntent analyze(String userQuery, AnalysisContext context);
}

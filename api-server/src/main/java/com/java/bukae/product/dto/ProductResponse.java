package com.java.bukae.product.dto;

public record ProductResponse(
        String productId,
        String title,
        Long originalPrice,
        Long salePrice,
        String currency,
        String thumbnailUrl,
        String affiliateLink,
        String mallName,
        Double rating
) {}
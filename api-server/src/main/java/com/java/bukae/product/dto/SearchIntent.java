package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;

import java.util.List;

public record SearchIntent(
        List<String> keywords,
        MallType mallType,
        String category,
        Integer maxPrice
) {}
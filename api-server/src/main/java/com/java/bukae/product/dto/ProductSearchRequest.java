package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;

public record ProductSearchRequest(
        String query,
        MallType targetMall
) {}
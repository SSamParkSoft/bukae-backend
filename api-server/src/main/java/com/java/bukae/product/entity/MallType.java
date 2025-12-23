package com.java.bukae.product.entity;

import lombok.Getter;

@Getter
public enum MallType {
    ALI_EXPRESS("알리익스프레스"),
    COUPANG("쿠팡"),
    ALL("전체");

    private final String description;
    MallType(String description) {
        this.description = description;
    }
}
package com.java.bukae.project.entity;

public enum ContentCategory {
    PRODUCT_PROMOTION,
    REVIEW,
    INFORMATION_TUTORIAL,
    TUTORIAL,
    DAILY_VLOG,
    VLOG,
    PERSONAL_BRANDING,
    EVENT_PROMOTION,
    VENUE_PROMOTION,
    ENTERTAINMENT;

    public static ContentCategory fromRaw(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            throw new IllegalArgumentException("category is blank");
        }
        return switch (rawCategory.trim().toUpperCase()) {
            case "TUTORIAL", "INFORMATION_TUTORIAL" -> INFORMATION_TUTORIAL;
            case "VLOG", "DAILY_VLOG" -> DAILY_VLOG;
            case "VENUE_PROMOTION", "EVENT_PROMOTION" -> EVENT_PROMOTION;
            default -> ContentCategory.valueOf(rawCategory.trim().toUpperCase());
        };
    }

    public ContentCategory canonical() {
        return switch (this) {
            case TUTORIAL, INFORMATION_TUTORIAL -> INFORMATION_TUTORIAL;
            case VLOG, DAILY_VLOG -> DAILY_VLOG;
            case VENUE_PROMOTION, EVENT_PROMOTION -> EVENT_PROMOTION;
            default -> this;
        };
    }

    public String canonicalName() {
        return canonical().name();
    }
}

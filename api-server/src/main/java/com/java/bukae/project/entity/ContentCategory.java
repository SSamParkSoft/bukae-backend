package com.java.bukae.project.entity;

public enum ContentCategory {
    PRODUCT_PROMOTION,
    INFORMATION,
    REVIEW,
    TUTORIAL,
    VLOG,
    SELF_NARRATIVE,
    CHALLENGE_MEME,
    INTERVIEW_TALK;

    public static ContentCategory fromRaw(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            throw new IllegalArgumentException("category is blank");
        }
        return switch (normalizeKey(rawCategory)) {
            case "PRODUCT_PROMO", "PRODUCT_PROMOTION" -> PRODUCT_PROMOTION;
            case "INFORMATION" -> INFORMATION;
            case "REVIEW" -> REVIEW;
            case "TUTORIAL" -> TUTORIAL;
            case "VLOG" -> VLOG;
            case "SELF_NARRATIVE" -> SELF_NARRATIVE;
            case "CHALLENGE_MEME" -> CHALLENGE_MEME;
            case "INTERVIEW_TALK" -> INTERVIEW_TALK;
            default -> ContentCategory.valueOf(normalizeKey(rawCategory));
        };
    }

    public ContentCategory canonical() {
        return this;
    }

    public String canonicalName() {
        return canonical().name();
    }

    public String frontendCategoryKey() {
        return switch (this) {
            case PRODUCT_PROMOTION -> "product-promo";
            case INFORMATION -> "information";
            case REVIEW -> "review";
            case VLOG -> "vlog";
            case SELF_NARRATIVE -> "self-narrative";
            case CHALLENGE_MEME -> "challenge-meme";
            case INTERVIEW_TALK -> "interview-talk";
            case TUTORIAL -> "tutorial";
        };
    }

    public String planningVariantKey() {
        return switch (this) {
            case PRODUCT_PROMOTION -> "product_promotion";
            case INFORMATION -> "information";
            case REVIEW -> "review";
            case VLOG -> "daily_vlog";
            case SELF_NARRATIVE -> "self_narrative";
            case CHALLENGE_MEME -> "challenge_meme";
            case INTERVIEW_TALK -> "interview_talk";
            case TUTORIAL -> "tutorial";
        };
    }

    private static String normalizeKey(String rawCategory) {
        return rawCategory.trim()
                .replace('-', '_')
                .replace(' ', '_')
                .toUpperCase();
    }
}

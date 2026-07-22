package com.java.bukae.user.service.payment;

public final class TossPaymentFailure extends RuntimeException {

    public enum Category {
        TEMPORARY,
        PERMANENT,
        UNKNOWN
    }

    private final Category category;
    private final String providerCode;
    private final int httpStatus;

    public TossPaymentFailure(Category category, String providerCode, int httpStatus) {
        super("Toss payment failure category=" + category + " code=" + safeCode(providerCode));
        this.category = category;
        this.providerCode = safeCode(providerCode);
        this.httpStatus = httpStatus;
    }

    public Category category() {
        return category;
    }

    public String providerCode() {
        return providerCode;
    }

    public int httpStatus() {
        return httpStatus;
    }

    private static String safeCode(String code) {
        if (code == null || code.isBlank()) {
            return "UNKNOWN";
        }
        String sanitized = code.replaceAll("[^A-Za-z0-9_.-]", "_");
        return sanitized.length() > 100 ? sanitized.substring(0, 100) : sanitized;
    }
}

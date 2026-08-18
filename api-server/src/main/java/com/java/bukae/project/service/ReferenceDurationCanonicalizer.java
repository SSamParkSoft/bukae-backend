package com.java.bukae.project.service;

import java.math.BigDecimal;
import java.math.BigInteger;

public final class ReferenceDurationCanonicalizer {

    public static final int SCALE = 3;
    public static final BigDecimal MAX_DURATION_SEC = new BigDecimal("180.000");

    private ReferenceDurationCanonicalizer() {
    }

    /** Validates the already AI-canonicalized duration; Backend never rounds it. */
    public static BigDecimal validateCanonical(Object raw) {
        BigDecimal source = decimal(raw);
        if (source.scale() > SCALE || source.signum() <= 0 || source.compareTo(MAX_DURATION_SEC) > 0) {
            throw invalid(ReferenceDurationContractException.PUBLIC_CODE);
        }
        return source.scale() == SCALE ? source : source.setScale(SCALE);
    }

    public static BigDecimal decimal(Object raw) {
        if (raw instanceof BigDecimal value) {
            return value;
        }
        if (raw instanceof BigInteger value) {
            return new BigDecimal(value);
        }
        if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long) {
            return BigDecimal.valueOf(((Number) raw).longValue());
        }
        if (raw instanceof Float || raw instanceof Double) {
            double value = ((Number) raw).doubleValue();
            if (!Double.isFinite(value)) {
                throw invalid("durationSec must be finite");
            }
            return BigDecimal.valueOf(value);
        }
        if (raw instanceof String value && !value.isBlank()) {
            try {
                return new BigDecimal(value.trim());
            } catch (NumberFormatException ignored) {
                // Fall through to the stable contract error.
            }
        }
        throw invalid("durationSec must be a finite decimal number");
    }

    private static ReferenceDurationContractException invalid(String message) {
        return new ReferenceDurationContractException(message);
    }
}

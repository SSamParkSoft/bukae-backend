package com.java.bukae.project.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;

public enum ReferenceUsageMode {
    STRUCTURE_TRANSFER("structure_transfer"),
    INSPIRATION_ONLY("inspiration_only");

    private final String wireValue;

    ReferenceUsageMode(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonCreator
    public static ReferenceUsageMode fromWireValue(String value) {
        if (value == null) {
            return null;
        }
        if (value.isBlank()) {
            throw new IllegalArgumentException("reference usage mode must not be blank");
        }
        String normalized = value.trim().toLowerCase();
        return Arrays.stream(values())
                .filter(mode -> mode.wireValue.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unsupported reference usage mode: " + value));
    }

    public static ReferenceUsageMode defaultIfNull(ReferenceUsageMode value) {
        return value != null ? value : INSPIRATION_ONLY;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }
}

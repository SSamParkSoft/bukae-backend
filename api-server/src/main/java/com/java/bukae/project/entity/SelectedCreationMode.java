package com.java.bukae.project.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;

public enum SelectedCreationMode {
    STANDARD("standard"),
    REFERENCE_TEMPLATE("reference_template");

    private final String wireValue;

    SelectedCreationMode(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonCreator
    public static SelectedCreationMode fromWireValue(String value) {
        if (value == null) {
            return null;
        }
        if (value.isBlank()) {
            throw new IllegalArgumentException("selected creation mode must not be blank");
        }
        String normalized = value.trim().toLowerCase();
        return Arrays.stream(values())
                .filter(mode -> mode.wireValue.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unsupported selected creation mode: " + value));
    }

    public static SelectedCreationMode defaultIfNull(SelectedCreationMode value) {
        return value != null ? value : STANDARD;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }
}

package com.java.bukae.project.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.UUID;

/** Durable admission identity, independent of workflow input and mutable saved metadata. */
final class ReferenceAdmissionFingerprint {
    private ReferenceAdmissionFingerprint() { }

    static String of(String normalizedUrl, String title, String memo, Collection<UUID> categoryIds) {
        StringBuilder canonical = new StringBuilder("reference-admission:v1;");
        append(canonical, normalizedUrl);
        append(canonical, title);
        append(canonical, memo);
        // Sets have no presentation order. Existing public validation still rejects duplicate input IDs.
        categoryIds.stream().map(UUID::toString).distinct().sorted().forEach(id -> append(canonical, id));
        try {
            return "v1:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static void append(StringBuilder canonical, String value) {
        // Length framing prevents separators inside user text from creating ambiguous representations.
        String normalized = value == null ? "" : value.trim();
        canonical.append(normalized.length()).append(':').append(normalized).append(';');
    }
}

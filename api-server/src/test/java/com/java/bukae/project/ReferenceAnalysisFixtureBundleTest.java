package com.java.bukae.project;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceAnalysisFixtureBundleTest {
    private static final String ROOT = "contracts/reference-analysis-common-insights-20260827/";

    @Test
    void canonicalBundleIsByteIdenticalBeforeAnyFixtureIsParsed() throws Exception {
        byte[] manifest = bytes("SHA256SUMS");
        assertThat(hex(manifest)).isEqualTo(text("BUNDLE_DIGEST").trim());
        for (String line : new String(manifest, StandardCharsets.UTF_8).split("\\n")) {
            if (line.isBlank()) continue;
            String[] fields = line.split("  ", 2);
            assertThat(fields).hasSize(2);
            assertThat(hex(bytes(fields[1]))).isEqualTo(fields[0]);
        }
    }

    private byte[] bytes(String name) throws IOException {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(ROOT + name)) {
            if (input == null) throw new IOException("missing canonical fixture " + name);
            return input.readAllBytes();
        }
    }

    private String text(String name) throws IOException { return new String(bytes(name), StandardCharsets.UTF_8); }
    private String hex(byte[] value) throws Exception { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
}

package com.java.bukae.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceFailure;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CommonReferenceAnalysisPublicBundleTest {
    private static final String ROOT = "contracts/reference-common-public-v3/";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void publicBundleIsByteIdenticalBeforeProducerOrConsumerUsesIt() throws Exception {
        byte[] sums = bytes("SHA256SUMS");
        assertThat(hex(sums)).isEqualTo(text("BUNDLE_DIGEST").trim());
        for (String line : new String(sums, StandardCharsets.UTF_8).split("\\n")) {
            if (line.isBlank()) continue;
            String[] fields = line.split("  ", 2);
            assertThat(fields).hasSize(2);
            assertThat(hex(bytes(fields[1]))).isEqualTo(fields[0]);
        }
    }

    @Test
    void createAndHistoryProducersMatchThePublicV3ConsumerFixtures() throws Exception {
        List<UUID> sourceIds = List.of(
                UUID.fromString("11111111-1111-4111-8111-111111111111"),
                UUID.fromString("22222222-2222-4222-8222-222222222222"));
        CommonReferenceAnalysis queued = CommonReferenceAnalysis.create(UUID.randomUUID(), sourceIds, "공통 분석", "key");
        ReflectionTestUtils.setField(queued, "commonAnalysisId", UUID.fromString("33333333-3333-4333-8333-333333333333"));
        assertFixture("create-queued.json", CommonReferenceAnalysisResponse.from(queued));

        CommonReferenceAnalysis failed = CommonReferenceAnalysis.create(UUID.randomUUID(), sourceIds, null, "key-2");
        ReflectionTestUtils.setField(failed, "commonAnalysisId", UUID.fromString("33333333-3333-4333-8333-333333333334"));
        failed.fail(ReferenceFailure.INTERNAL);
        assertFixture("history-failed.json", CommonReferenceAnalysisResponse.from(failed));
    }

    private void assertFixture(String name, CommonReferenceAnalysisResponse response) throws Exception {
        JsonNode expected;
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(ROOT + name)) {
            if (input == null) throw new IOException("missing fixture " + name);
            expected = objectMapper.readTree(input);
        }
        JsonNode actual = objectMapper.valueToTree(response);
        assertThat(actual).isEqualTo(expected);
    }

    private byte[] bytes(String name) throws IOException {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(ROOT + name)) {
            if (input == null) throw new IOException("missing fixture " + name);
            return input.readAllBytes();
        }
    }

    private String text(String name) throws IOException { return new String(bytes(name), StandardCharsets.UTF_8); }
    private String hex(byte[] value) throws Exception { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
}

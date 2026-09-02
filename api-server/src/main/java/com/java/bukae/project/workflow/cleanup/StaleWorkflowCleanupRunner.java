package com.java.bukae.project.workflow.cleanup;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.stale-cleanup", name = "enabled", havingValue = "true")
public class StaleWorkflowCleanupRunner implements ApplicationRunner {
    private final StaleWorkflowCleanupProperties properties;
    private final ObjectMapper objectMapper;
    private final StaleWorkflowCleanupService service;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (properties.getManifestPath() == null || properties.getManifestSha256() == null
                || !properties.getManifestSha256().matches("[A-Fa-f0-9]{64}")) {
            throw new IllegalStateException("cleanup manifest path and SHA-256 are required");
        }
        byte[] bytes = Files.readAllBytes(Path.of(properties.getManifestPath()));
        String actual = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        if (!actual.equalsIgnoreCase(properties.getManifestSha256())) {
            throw new IllegalStateException("cleanup manifest checksum mismatch");
        }
        service.execute(objectMapper.readValue(bytes, StaleWorkflowCleanupManifest.class));
    }
}

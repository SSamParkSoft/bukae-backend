package com.java.bukae.project.workflow;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class HealthGroupsConfigurationTest {

    @Test
    void livenessAndReferenceAnalysisGroupsAreSeparate() throws IOException {
        try (InputStream stream = getClass().getResourceAsStream("/application.properties")) {
            assertThat(stream).isNotNull();
            String properties = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(properties)
                    .contains("management.endpoint.health.group.liveness.include=livenessState,ping")
                    .contains("management.endpoint.health.group.reference-analysis.include=temporalDispatchReadiness")
                    .contains("management.endpoint.health.group.liveness.show-details=never")
                    .contains("management.endpoint.health.group.reference-analysis.show-details=always");
        }
    }
}

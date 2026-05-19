package com.java.bukae.common.logging;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MdcScopeTest {

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void putAll_shouldRestorePreviousValues() {
        MDC.put("projectId", "before");

        try (MdcScope ignored = MdcScope.putAll(Map.of(
                "projectId", "after",
                "workflowId", "workflow-1"
        ))) {
            assertThat(MDC.get("projectId")).isEqualTo("after");
            assertThat(MDC.get("workflowId")).isEqualTo("workflow-1");
        }

        assertThat(MDC.get("projectId")).isEqualTo("before");
        assertThat(MDC.get("workflowId")).isNull();
    }

    @Test
    void put_shouldRemoveBlankValueInsideScopeAndRestoreAfterClose() {
        MDC.put("failureCategory", "timeout");

        try (MdcScope ignored = MdcScope.put("failureCategory", "")) {
            assertThat(MDC.get("failureCategory")).isNull();
        }

        assertThat(MDC.get("failureCategory")).isEqualTo("timeout");
    }
}

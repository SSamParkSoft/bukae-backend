package com.java.bukae.security.mcp;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.SimpleTriggerContext;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class McpCredentialCleanupSchedulerTest {
    @Test
    void dedicatedDailyUtcTaskUsesBoundsAndShutsDownWithContext() {
        var cleanup = mock(McpCredentialCleanupService.class);
        var executor = mock(ThreadPoolTaskScheduler.class);
        var scheduler = new McpCredentialCleanupScheduler(cleanup, executor);
        scheduler.start();
        var task = ArgumentCaptor.forClass(Runnable.class);
        var trigger = ArgumentCaptor.forClass(Trigger.class);
        verify(executor).initialize();
        verify(executor).schedule(task.capture(), trigger.capture());
        var clock = Clock.fixed(Instant.parse("2026-10-24T03:59:00Z"), ZoneOffset.UTC);
        assertThat(trigger.getValue().nextExecution(new SimpleTriggerContext(clock)))
                .isEqualTo(Instant.parse("2026-10-24T04:00:00Z"));
        task.getValue().run();
        verify(cleanup).cleanup(250, 20);
        scheduler.close();
        verify(executor).shutdown();
    }
}

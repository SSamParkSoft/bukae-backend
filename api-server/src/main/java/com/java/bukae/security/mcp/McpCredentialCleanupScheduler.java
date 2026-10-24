package com.java.bukae.security.mcp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;

import java.time.ZoneOffset;

/** Owns a dedicated executor so enabling MCP never changes the shared/web scheduler selection. */
public final class McpCredentialCleanupScheduler implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(McpCredentialCleanupScheduler.class);
    private final McpCredentialCleanupService cleanup;
    private final ThreadPoolTaskScheduler scheduler;

    public McpCredentialCleanupScheduler(McpCredentialCleanupService cleanup) {
        this(cleanup, new ThreadPoolTaskScheduler());
    }

    McpCredentialCleanupScheduler(McpCredentialCleanupService cleanup, ThreadPoolTaskScheduler scheduler) {
        this.cleanup = cleanup;
        this.scheduler = scheduler;
    }

    public void start() {
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("mcp-credential-cleanup-");
        scheduler.setErrorHandler(error -> log.error("MCP credential cleanup failed; next daily run will retry", error));
        scheduler.initialize();
        scheduler.schedule(() -> cleanup.cleanup(250, 20), new CronTrigger("0 0 4 * * *", ZoneOffset.UTC));
    }

    @Override
    public void close() {
        scheduler.shutdown();
    }
}

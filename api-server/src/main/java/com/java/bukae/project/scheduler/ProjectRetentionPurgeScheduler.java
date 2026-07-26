package com.java.bukae.project.scheduler;

import com.java.bukae.project.service.ProjectRetentionPurgeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectRetentionPurgeScheduler {

    private final ProjectRetentionPurgeService purgeService;

    @Value("${app.project-retention.purge-enabled:false}")
    private boolean purgeEnabled;

    @Scheduled(fixedDelayString = "${app.project-retention.purge-interval-ms:30000}")
    public void purgeDueProjects() {
        if (!purgeEnabled) {
            return;
        }
        try {
            purgeService.processDueBatch();
        } catch (RuntimeException exception) {
            log.warn("project retention purge batch failed: type={}", exception.getClass().getSimpleName());
        }
    }
}

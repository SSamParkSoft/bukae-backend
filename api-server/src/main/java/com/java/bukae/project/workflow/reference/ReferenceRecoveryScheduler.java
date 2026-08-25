package com.java.bukae.project.workflow.reference;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ReferenceRecoveryScheduler {
    private final ReferenceRecoveryOrchestrator orchestrator;

    @Scheduled(fixedDelayString = "${app.temporal.reference-recovery-interval-ms:30000}")
    public void run() {
        orchestrator.runOnce();
    }
}

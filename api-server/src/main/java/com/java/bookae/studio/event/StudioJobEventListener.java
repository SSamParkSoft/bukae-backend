package com.java.bookae.studio.event;

import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class StudioJobEventListener {

    private final SimpMessagingTemplate messagingTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobStatusChange(StudioJobStatusChangedEvent event) {
        var studioJob = event.getStudioJob();
        var jobId = studioJob.getId().toString();
        messagingTemplate.convertAndSend("/topic/studio/jobs/" + jobId, studioJob);
    }
}

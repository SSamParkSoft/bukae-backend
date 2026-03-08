package com.java.bukae.studio.outbox;

import com.java.bukae.common.outbox.model.OutboxMessageCommand;
import com.java.bukae.common.outbox.service.OutboxEventService;
import com.java.bukae.studio.entity.StudioJob;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StudioOutboxService {

    private static final String AGGREGATE_TYPE = "STUDIO_JOB";
    private static final String EVENT_TYPE = "STUDIO_JOB_CREATED";

    private final OutboxEventService outboxEventService;
    private final StudioOutboxMessageFactory studioOutboxMessageFactory;

    public void enqueueStudioJob(StudioJob studioJob) {
        OutboxMessageCommand command = studioOutboxMessageFactory.buildJobRequest(studioJob);
        outboxEventService.enqueue(
                AGGREGATE_TYPE,
                studioJob.getId().toString(),
                EVENT_TYPE,
                command);
    }
}

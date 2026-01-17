package com.java.bukae.studio.event;

import com.java.bukae.studio.dto.job.StudioJobRequest;
import com.java.bukae.studio.entity.StudioJob;

public record StudioJobCreatedEvent(
        StudioJob studioJob,
        StudioJobRequest request
) {}
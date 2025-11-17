package com.java.bookae.studio.event;

import com.java.bookae.studio.entity.StudioJob;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class StudioJobStatusChangedEvent {
    private final StudioJob studioJob;
}

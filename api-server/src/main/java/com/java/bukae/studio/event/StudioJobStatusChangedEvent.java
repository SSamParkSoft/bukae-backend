package com.java.bukae.studio.event;

import com.java.bukae.studio.entity.StudioJob;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class StudioJobStatusChangedEvent {
    private final StudioJob studioJob;
}

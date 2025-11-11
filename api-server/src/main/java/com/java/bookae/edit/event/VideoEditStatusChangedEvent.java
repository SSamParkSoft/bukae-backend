package com.java.bookae.edit.event;

import com.java.bookae.edit.entity.VideoEdit;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class VideoEditStatusChangedEvent {
    private final VideoEdit videoEdit;
}


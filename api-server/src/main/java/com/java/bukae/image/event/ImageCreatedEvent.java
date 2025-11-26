package com.java.bukae.image.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.UUID;

@Getter
public class ImageCreatedEvent {

    private final UUID imageId;
    private final String productDescription;

    public ImageCreatedEvent(UUID imageId, String productDescription) {
        this.imageId = imageId;
        this.productDescription = productDescription;
    }
}

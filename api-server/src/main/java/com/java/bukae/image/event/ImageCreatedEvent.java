package com.java.bukae.image.event;

import java.util.UUID;

public record ImageCreatedEvent(UUID imageId, String productDescription) {
}
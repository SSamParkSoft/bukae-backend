package com.java.bukae.project.repository;
import java.time.LocalDateTime;
import java.util.UUID;
public interface CombinedHistoryKeyProjection {
    String getItemType();
    UUID getItemId();
    LocalDateTime getOccurredAt();
}

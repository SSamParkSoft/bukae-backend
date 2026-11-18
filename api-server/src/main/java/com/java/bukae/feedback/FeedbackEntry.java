package com.java.bukae.feedback;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Canonical, server-owned submission. acceptedAt is the first admission time, independent of worker lag. */
public record FeedbackEntry(UUID userId, UUID requestKey, String category, List<String> areas,
                            String message, String sourcePage, Instant acceptedAt) {}

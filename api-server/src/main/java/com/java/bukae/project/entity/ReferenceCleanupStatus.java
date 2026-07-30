package com.java.bukae.project.entity;

public enum ReferenceCleanupStatus {
    NOT_APPLICABLE,
    PENDING_ACK,
    DELETE_PENDING,
    DELETED,
    EXPIRED,
    FAILED_RETRYABLE
}

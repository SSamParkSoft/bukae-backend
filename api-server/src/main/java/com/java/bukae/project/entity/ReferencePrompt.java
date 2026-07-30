package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@Table(name = "reference_prompts", indexes = {
        @Index(name = "idx_reference_prompts_user_created", columnList = "user_id, created_at"),
        @Index(name = "uk_reference_prompts_idempotency", columnList = "user_id, idempotency_key", unique = true)
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReferencePrompt extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "prompt_id", nullable = false, columnDefinition = "uuid")
    private UUID promptId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 20)
    private ReferenceSourceType sourceType;

    @Column(name = "source_id", nullable = false, columnDefinition = "uuid")
    private UUID sourceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReferencePromptPhase phase;

    @Column(name = "question_number", nullable = false)
    private int questionNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ReferencePromptStatus status = ReferencePromptStatus.QUEUED;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private ReferenceFailure failure;

    @Column(name = "prompt_text", columnDefinition = "text")
    private String promptText;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    public static ReferencePrompt create(
            UUID userId,
            ReferenceSourceType sourceType,
            UUID sourceId,
            ReferencePromptPhase phase,
            int questionNumber,
            String idempotencyKey
    ) {
        return ReferencePrompt.builder()
                .promptId(UUID.randomUUID())
                .userId(userId)
                .sourceType(sourceType)
                .sourceId(sourceId)
                .phase(phase)
                .questionNumber(questionNumber)
                .idempotencyKey(idempotencyKey)
                .build();
    }

    public void complete(String promptText) {
        this.promptText = promptText;
        this.status = ReferencePromptStatus.COMPLETED;
        this.failure = null;
    }

    public void fail(ReferenceFailure failure) {
        this.status = ReferencePromptStatus.FAILED;
        this.failure = failure;
    }
}

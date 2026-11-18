package com.java.bukae.feedback;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class FeedbackRequestTest {
    @Test
    void canonicalizesOptionsAndTextBeforeComputingIdempotency() {
        var draft = new FeedbackRequest("BUG", List.of("PROJECTS", "REFERENCE", "PROJECTS"),
                "\uFEFF\u1112\u1161\u11AB\u00A0", "ANALYSIS").normalized();
        assertThat(draft.areas()).containsExactly("PROJECTS", "REFERENCE");
        assertThat(draft.message()).isEqualTo("한");
        assertThat(new FeedbackRequest("BUG", List.of("PLANNING"), "  ", "HOME").normalized().message()).isNull();
    }

    @Test
    void limitCountsUnicodeCodePointsAfterNfc() {
        var message = "🌱".repeat(300);
        assertThat(new FeedbackRequest("BUG", List.of("OTHER"), message, "HOME").normalized().message())
                .isEqualTo(message);
        assertThatThrownBy(() -> new FeedbackRequest("BUG", List.of("OTHER"), message + "한", "HOME").normalized())
                .isInstanceOf(FeedbackRequest.InvalidField.class);
    }

    @Test
    void rejectDraftsThatCouldNotBeWrittenToPostgres() {
        List.of(
                new FeedbackRequest(null, List.of("REFERENCE"), null, "HOME"),
                new FeedbackRequest("BUG", Arrays.asList("OTHER", null), "x", "HOME"),
                new FeedbackRequest("BUG", List.of(), null, "HOME"),
                new FeedbackRequest("OTHER", List.of("PROJECTS"), " ", "HOME"),
                new FeedbackRequest("BUG", List.of("OTHER"), null, "HOME"),
                new FeedbackRequest("BUG", List.of("REFERENCE"), null, "/projects/secret"),
                new FeedbackRequest("BUG", List.of("REFERENCE"), "\0", "HOME"),
                new FeedbackRequest("BUG", List.of("REFERENCE"), "\uD800", "HOME")
        ).forEach(draft -> assertThatThrownBy(draft::normalized).isInstanceOf(FeedbackRequest.InvalidField.class));
    }
}

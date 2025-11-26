package com.java.bukae.gemini.dto;

import lombok.Getter;
import java.util.List;

@Getter
public class GeminiResponse {
    private List<Candidate> candidates;

    @Getter
    public static class Candidate {
        private Content content;
    }

    @Getter
    public static class Content {
        private List<Part> parts;
        private String role;
    }

    @Getter
    public static class Part {
        private String text;
    }
}

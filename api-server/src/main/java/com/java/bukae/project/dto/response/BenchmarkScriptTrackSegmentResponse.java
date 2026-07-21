package com.java.bukae.project.dto.response;

import java.util.List;

public record BenchmarkScriptTrackSegmentResponse(
        String id,
        Double startTimeSec,
        Double endTimeSec,
        String text,
        List<String> sourceUnitIds,
        String confidence
) {
}

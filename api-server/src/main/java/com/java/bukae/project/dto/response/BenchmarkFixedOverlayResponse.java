package com.java.bukae.project.dto.response;

import java.util.List;

public record BenchmarkFixedOverlayResponse(
        String id,
        String type,
        String text,
        Double firstSeenSec,
        List<Double> appearanceStartSecs,
        List<String> sourceUnitIds
) {
}

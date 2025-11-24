package com.java.bukae.studio.dto;

import com.java.bukae.studio.entity.JobType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class StudioJobRequest {

    @NotNull(message = "Product ID is required")
    private UUID productId;

    @NotNull(message = "Job type is required")
    private JobType jobType;

    @Valid
    @NotEmpty
    private List<ImageScriptPair> imageScriptPairs;
}

package com.java.bookae.studio.dto;

import com.java.bookae.studio.entity.JobType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
public class StudioJobRequest {

    @NotNull(message = "Video ID is required")
    private UUID videoId;

    @NotNull(message = "Job type is required")
    private JobType jobType;

    private Map<String, Object> productInfo;

    @URL(message = "Source video URL must be a valid URL")
    private String sourceVideoUrl; // For EDIT_USER_VIDEO

    private List<@URL(message = "Image URL must be a valid URL") String> sourceImageUrls; // For GENERATE_FROM_ASSETS
}

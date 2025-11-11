package com.java.bookae.video.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class VideoRequest {
    @NotBlank(message = "Video name cannot be blank")
    private String videoName;
    private String description;
}

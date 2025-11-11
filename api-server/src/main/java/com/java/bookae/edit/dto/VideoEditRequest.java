package com.java.bookae.edit.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

@Data
public class VideoEditRequest {
    @NotBlank(message = "Raw video URL cannot be blank")
    @URL(message = "Raw video URL must be a valid URL")
    private String rawVideoUrl;

    @NotBlank(message = "Product URL cannot be blank")
    @URL(message = "Product URL must be a valid URL")
    private String productUrl;
}

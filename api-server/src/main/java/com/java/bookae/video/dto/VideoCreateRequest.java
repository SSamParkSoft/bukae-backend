package com.java.bookae.video.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

import java.util.UUID;

@Data
public class VideoCreateRequest {

    private String title;

    @NotNull
    @URL
    private String url;

    @NotNull
    private UUID studioJobId;
}

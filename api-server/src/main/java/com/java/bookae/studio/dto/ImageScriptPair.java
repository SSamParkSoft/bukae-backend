package com.java.bookae.studio.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

@Data
public class ImageScriptPair {

    @NotBlank
    @URL
    private String imageUrl;

    @NotBlank
    private String script;
}

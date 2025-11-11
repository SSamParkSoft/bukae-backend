package com.java.bookae.script.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

@Data
public class ScriptRequest {
    @NotBlank(message = "Product URL cannot be blank")
    @URL(message = "Product URL must be a valid URL")
    private String productUrl;
}

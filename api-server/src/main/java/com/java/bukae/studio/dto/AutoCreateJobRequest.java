package com.java.bukae.studio.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class AutoCreateJobRequest extends StudioJobRequest {

    @Valid
    @NotEmpty
    private List<ImageScriptPair> imageScriptPairs;
}
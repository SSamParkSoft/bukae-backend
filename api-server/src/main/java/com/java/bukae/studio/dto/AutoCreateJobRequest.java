package com.java.bukae.studio.dto;

import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class AutoCreateJobRequest extends StudioJobRequest {
    @Valid
    @NotNull
    private VideoEncodingRequestDto encodingRequest;
}
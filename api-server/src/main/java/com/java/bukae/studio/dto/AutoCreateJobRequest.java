package com.java.bukae.studio.dto;

import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class AutoCreateJobRequest extends StudioJobRequest {

    // 프론트엔드가 생성한 렌더링 명세서 전체
    @Valid
    @NotNull
    private VideoEncodingRequestDto encodingRequest;
}
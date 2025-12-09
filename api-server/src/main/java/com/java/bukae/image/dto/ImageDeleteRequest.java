package com.java.bukae.image.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class ImageDeleteRequest {

    @NotNull(message = "삭제할 이미지 ID는 필수입니다.")
    private Long id;
}
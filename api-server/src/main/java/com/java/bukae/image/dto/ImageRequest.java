package com.java.bukae.image.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.validator.constraints.URL;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ImageRequest {

    private Long id;

    @NotNull(message = "상품 ID는 필수입니다.")
    private Long productId;

    @NotBlank(message = "이미지 URL은 필수입니다.")
    @URL(message = "유효한 URL 형식이 아닙니다.")
    private String url;

    private String filename;

    private String analysis;
}
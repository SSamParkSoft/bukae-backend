package com.java.bookae.image.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

/**
 * 이미지 생성 및 수정을 위한 요청 DTO
 */
@Data
public class ImageRequest {

    /**
     * 이미지 URL
     */
    @NotBlank(message = "Image URL is required")
    @URL(message = "Image URL must be a valid URL")
    private String url;

    /**
     * 이미지 파일명 (선택 사항)
     */
    private String filename;
}

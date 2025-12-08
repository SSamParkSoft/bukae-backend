package com.java.bukae.image.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.java.bukae.image.entity.Image;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "이미지 정보 응답")
public class ImageResponse {

    @Schema(description = "이미지 ID (TSID)", type = "string", example = "495829102938123")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @Schema(description = "이미지 URL")
    private String url;

    @Schema(description = "파일명")
    private String filename;

    @Schema(description = "이미지 분석 내용")
    private String analysis;

    public static ImageResponse from(Image image) {
        return ImageResponse.builder()
                .id(image.getId())
                .url(image.getUrl())
                .filename(image.getFilename())
                .analysis(image.getAnalysis())
                .build();
    }
}
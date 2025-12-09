package com.java.bukae.image.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "AI 쇼츠 대본 응답")
public class ScriptResponse {

    @Schema(description = "이미지 ID (TSID)", type = "string", example = "495829102938123")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @Schema(description = "생성된 대본 내용")
    private String script;
}
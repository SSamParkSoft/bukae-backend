package com.java.bukae.studio.dto.encoding.layer;

import com.java.bukae.studio.dto.encoding.effect.MotionDto;
import com.java.bukae.studio.dto.encoding.style.TransformDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "이미지 레이어 설정 (상품 이미지 등)")
public record ImageLayerDto(

                @NotBlank @Schema(description = "이미지 파일 URL (S3/CDN)", example = "https://cdn.supabase.co/images/product_01.png") String url,

                @Schema(description = "이미지 맞춤 방식 (CSS object-fit 유사)", example = "cover", allowableValues = {
                                "cover", "contain", "fill" }) String fit,

                @Valid @Schema(description = "위치 및 크기 변환 정보 (좌표, 스케일)") TransformDto transform,

                @Valid @Schema(description = "이미지 모션 효과 (Pan, Zoom, Rotate)") MotionDto motion) {
}
package com.java.bukae.user.dto.mall;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * <h2>쇼핑몰 트래킹 ID 설정 요청 DTO</h2>
 */
@Schema(description = "쇼핑몰 트래킹 ID 설정 요청")
public record MallConfigRequest(
                @NotBlank(message = "쇼핑몰 타입은 필수입니다.") @Pattern(regexp = "ALI_EXPRESS|COUPANG", message = "지원하지 않는 쇼핑몰 타입입니다.") @Schema(description = "쇼핑몰 타입", example = "ALI_EXPRESS", allowableValues = {
                                "ALI_EXPRESS", "COUPANG" }) String mallType,

                @NotBlank(message = "트래킹 ID는 필수입니다.") @Size(max = 100, message = "트래킹 ID는 100자를 초과할 수 없습니다.") @Schema(description = "발급받은 제휴 트래킹 ID", example = "my_ali_tracking_777") String trackingId) {
}
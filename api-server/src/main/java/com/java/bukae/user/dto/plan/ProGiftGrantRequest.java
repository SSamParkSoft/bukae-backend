package com.java.bukae.user.dto.plan;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ProGiftGrantRequest(
        @NotBlank @Email @Size(max = 100)
        @Schema(description = "지급 대상 계정에 등록된 이메일. 대소문자까지 동일하게 입력합니다.", example = "user@example.com")
        String email,
        @NotNull
        @Schema(description = "새 지급마다 새 UUID를 생성합니다. 같은 지급을 재시도할 때는 최초 UUID를 그대로 사용합니다.",
                example = "458d7982-44f4-40b7-b5d7-fdcea8323916")
        UUID requestId
) {}

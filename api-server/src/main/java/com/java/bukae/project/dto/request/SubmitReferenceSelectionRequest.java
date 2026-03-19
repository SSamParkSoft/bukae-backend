package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "참고 요소 선택 요청")
public record SubmitReferenceSelectionRequest(
        @NotEmpty(message = "최소 1개 이상의 참고 요소를 선택해야 합니다.")
        @Size(max = 10, message = "참고 요소는 최대 10개까지 선택할 수 있습니다.")
        @Schema(description = "선택한 참고 요소", example = "[\"structure\", \"subtitle_style\"]")
        List<String> selectedDimensions,

        @Size(max = 1000, message = "선택 메모는 1000자를 초과할 수 없습니다.")
        @Schema(description = "선택 사유 메모", example = "구조와 자막 리듬은 참고하되 문구는 바꾸고 싶음")
        String selectionNotes
) {
}

package com.java.bukae.studio.dto.request;

import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "자동 영상 생성 요청 DTO (JobType: AUTO_CREATE_VIDEO_FROM_DATA)")
public class AutoCreateJobRequest extends StudioJobRequest {

    @Valid
    @NotNull
    @Schema(description = "영상 인코딩 및 구성 상세 설정", requiredMode = Schema.RequiredMode.REQUIRED)
    private VideoEncodingRequestDto encodingRequest;

    @Override
    public StudioJob toEntity(UUID userId) {
        return StudioJob.builder()
                .userId(userId)
                .jobType(this.getJobType())
                .status(StudioJobStatus.PENDING)
                .requestPayload(this.encodingRequest)
                .build();
    }
}

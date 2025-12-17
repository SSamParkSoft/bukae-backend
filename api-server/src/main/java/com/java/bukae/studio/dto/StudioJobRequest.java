package com.java.bukae.studio.dto;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.java.bukae.studio.entity.JobType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXISTING_PROPERTY,
        property = "jobType",
        visible = true
)
@JsonSubTypes({
        @JsonSubTypes.Type(value = AutoCreateJobRequest.class, name = "AUTO_CREATE_VIDEO_FROM_DATA")
})
@Schema(
        description = "영상 생성 요청 공통 DTO (추상 클래스)",
        discriminatorProperty = "jobType",
        subTypes = {AutoCreateJobRequest.class}
)
public abstract class StudioJobRequest {

    @NotNull
    @Schema(
            description = "작업 유형 (이 값에 따라 요청 구조가 결정됩니다)",
            example = "AUTO_CREATE_VIDEO_FROM_DATA",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    private JobType jobType;
}
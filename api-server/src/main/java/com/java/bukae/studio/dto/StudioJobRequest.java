package com.java.bukae.studio.dto;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.java.bukae.studio.entity.JobType;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.UUID;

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
public abstract class StudioJobRequest {

    @NotNull
    private Long productId;

    @NotNull
    private JobType jobType;
}
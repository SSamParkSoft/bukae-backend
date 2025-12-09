package com.java.bukae.studio.dto;

import com.java.bukae.studio.entity.StudioJobStatus;
import lombok.Data;

import java.util.Map;

@Data
public class StudioJobStatusUpdateRequest {
    private StudioJobStatus status;
    private Map<String, Object> progressDetail;
    private String resultVideoUrl;
    private String errorMessage;
}

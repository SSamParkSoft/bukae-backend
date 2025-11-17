package com.java.bookae.studio.dto;

import com.java.bookae.studio.entity.StudioJobStatus;
import lombok.Data;

@Data
public class StudioJobStatusUpdateRequest {
    private StudioJobStatus status;
    private String progressDetail;
    private String resultVideoUrl;
    private String errorMessage;
}

package com.java.bukae.studio.dto.request;

import com.java.bukae.studio.entity.StudioJobStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Map;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudioJobStatusUpdateRequest {
    private StudioJobStatus status;
    private Map<String, Object> progressDetail;
    private String resultVideoUrl;
    private String errorMessage;

    public boolean hasError() {
        return errorMessage != null && !errorMessage.isBlank();
    }
}

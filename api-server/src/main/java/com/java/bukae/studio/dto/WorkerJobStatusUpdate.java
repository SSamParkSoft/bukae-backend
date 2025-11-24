package com.java.bukae.studio.dto;

import com.java.bukae.studio.entity.StudioJobStatus;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class WorkerJobStatusUpdate {
    private UUID jobId;
    private StudioJobStatus status;
    private String progressDetail;
    private String resultVideoUrl;
    private String errorMessage;
}

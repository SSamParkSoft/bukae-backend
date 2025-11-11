package com.java.bookae.edit.dto;

import com.java.bookae.edit.entity.VideoEditStatus;
import lombok.Data;

@Data
public class VideoEditStatusUpdateRequest {
    private VideoEditStatus status;
    private String finalVideoUrl;
}
package com.java.bookae.edit.dto;

import com.java.bookae.edit.entity.VideoEditStatus;
import lombok.Data;

@Data
public class VideoEditProgressUpdateRequest {
    private VideoEditStatus status;
    private String progressDetail;
    private String finalVideoUrl; // 완료 시 최종 URL을 함께 받기 위함
}

package com.java.bukae.image.dto;

import com.java.bukae.image.entity.ShortsScriptType;
import lombok.Data;


import java.util.List;
import java.util.UUID;

@Data
public class ScriptRequest {
    private UUID productId;

    private ShortsScriptType type;

    private List<UUID> imageIds;
}
package com.java.bookae.script.dto;

import com.java.bookae.script.entity.Script;
import com.java.bookae.script.entity.ScriptStatus;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
public class ScriptResponse {
    private UUID id;
    private String productUrl;
    private ScriptStatus status;
    private String generatedScript;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public ScriptResponse(Script script) {
        this.id = script.getId();
        this.productUrl = script.getProductUrl();
        this.status = script.getStatus();
        this.generatedScript = script.getGeneratedScript();
        this.createdAt = script.getCreatedAt();
        this.updatedAt = script.getUpdatedAt();
    }
}

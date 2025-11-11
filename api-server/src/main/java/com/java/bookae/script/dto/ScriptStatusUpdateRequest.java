package com.java.bookae.script.dto;

import com.java.bookae.script.entity.ScriptStatus;
import lombok.Data;

@Data
public class ScriptStatusUpdateRequest {
    private ScriptStatus status;
    private String generatedScript;
}

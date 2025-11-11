package com.java.bookae.script.event;

import com.java.bookae.script.dto.ScriptResponse;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class ScriptStatusChangedEvent extends ApplicationEvent {

    private final ScriptResponse scriptResponse;

    public ScriptStatusChangedEvent(ScriptResponse scriptResponse) {
        super(scriptResponse); // Event source is the scriptResponse itself
        this.scriptResponse = scriptResponse;
    }
}

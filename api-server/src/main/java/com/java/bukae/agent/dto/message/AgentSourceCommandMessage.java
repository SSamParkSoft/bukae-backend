package com.java.bukae.agent.dto.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentSourceCommandMessage implements Serializable {

    private String message_id;
    private UUID job_id;
    private UUID user_id;
    private long state_version;
    private long command_version;
    private String workflow_version;
    private String video_url;
    private String product_info_url;
    private String product_info_text;
    private List<String> product_image_urls;
    private Map<String, Object> state_snapshot;
}

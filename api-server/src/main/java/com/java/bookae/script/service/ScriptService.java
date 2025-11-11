package com.java.bookae.script.service;

import com.java.bookae.exception.ResourceNotFoundException;
import com.java.bookae.script.dto.ScriptRequest;
import com.java.bookae.script.dto.ScriptResponse;
import com.java.bookae.script.entity.Script;
import com.java.bookae.script.entity.ScriptStatus;
import com.java.bookae.script.event.ScriptStatusChangedEvent;
import com.java.bookae.script.repository.ScriptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import com.java.bookae.config.RabbitMQConfig;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class ScriptService {

    private final ScriptRepository scriptRepository;
    private final RabbitTemplate rabbitTemplate;
    private final ApplicationEventPublisher eventPublisher;

    private static final String ROUTING_KEY = RabbitMQConfig.SCRIPT_QUEUE;

    @Transactional
    public Script createScriptJob(ScriptRequest request) {
        Script script = new Script();
        script.setProductUrl(request.getProductUrl());
        script.setStatus(ScriptStatus.PENDING);

        Script savedScript = scriptRepository.save(script);

        Map<String, String> taskRequest = new HashMap<>();
        taskRequest.put("scriptId", savedScript.getId().toString());
        taskRequest.put("productUrl", savedScript.getProductUrl());
        rabbitTemplate.convertAndSend(RabbitMQConfig.EXCHANGE, ROUTING_KEY, taskRequest);

        return savedScript;
    }

    public Script getScriptById(UUID scriptId) {
        return scriptRepository.findById(scriptId)
                .orElseThrow(() -> new ResourceNotFoundException("Script not found with id: " + scriptId));
    }

    @Transactional
    public ScriptResponse updateScriptStatus(UUID scriptId, com.java.bookae.script.dto.ScriptStatusUpdateRequest request) {
        Script script = getScriptById(scriptId);
        script.setStatus(request.getStatus());
        if (request.getGeneratedScript() != null) {
            script.setGeneratedScript(request.getGeneratedScript());
        }
        Script updatedScript = scriptRepository.save(script);
        ScriptResponse scriptResponse = new ScriptResponse(updatedScript);

        // 트랜잭션이 성공적으로 커밋된 후에만 웹소켓 메시지를 보내도록 이벤트를 발행합니다.
        eventPublisher.publishEvent(new ScriptStatusChangedEvent(scriptResponse));

        return scriptResponse;
    }
}

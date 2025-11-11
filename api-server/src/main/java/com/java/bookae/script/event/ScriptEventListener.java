package com.java.bookae.script.event;

import com.java.bookae.script.dto.ScriptResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class ScriptEventListener {

    private final SimpMessagingTemplate messagingTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleScriptStatusChange(ScriptStatusChangedEvent event) {
        ScriptResponse scriptResponse = event.getScriptResponse();
        String scriptId = scriptResponse.getId().toString();

        // DB 트랜잭션이 성공적으로 완료된 후에만 웹소켓 메시지를 전송합니다.
        messagingTemplate.convertAndSend("/topic/scripts/" + scriptId, scriptResponse);
    }
}

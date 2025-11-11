package com.java.bookae.edit.event;

import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class VideoEditEventListener {

    private final SimpMessagingTemplate messagingTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleVideoEditStatusChange(VideoEditStatusChangedEvent event) {
        var videoEdit = event.getVideoEdit();
        var editId = videoEdit.getId().toString();
        messagingTemplate.convertAndSend("/topic/edits/" + editId, videoEdit);
    }
}


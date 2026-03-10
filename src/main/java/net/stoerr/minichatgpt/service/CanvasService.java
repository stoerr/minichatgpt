package net.stoerr.minichatgpt.service;

import net.stoerr.minichatgpt.model.ConversationEntity;
import org.springframework.stereotype.Service;

@Service
public class CanvasService {

    private final ConversationService conversationService;

    public CanvasService(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    public ConversationEntity updateCanvas(String conversationId, String markdown, String updatedBy) {
        return conversationService.updateCanvas(conversationId, markdown, updatedBy);
    }
}

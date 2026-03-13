package net.stoerr.minichatgpt.service;

import java.util.List;
import net.stoerr.minichatgpt.model.MessageEntity;
import org.springframework.stereotype.Service;

/**
 * Compacts conversation history into a short summary exchange.
 */
@Service
public class ConversationSummaryService {

    private final ConversationService conversationService;

    public ConversationSummaryService(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    public String compactSummary(List<MessageEntity> messages) {
        StringBuilder builder = new StringBuilder("Let me summarize our previous conversation:");
        for (MessageEntity message : messages) {
            if ("user".equals(message.getRole()) || "assistant".equals(message.getRole())) {
                builder.append("\n- ").append(message.getRole()).append(": ").append(message.getContent());
            }
        }
        return builder.toString();
    }

    public void compactConversation(String conversationId) {
        ConversationView view = conversationService.getConversationViewOrThrow(conversationId);
        String summary = compactSummary(view.activeMessages());
        conversationService.replaceWithCompactMessage(conversationId, summary);
    }
}

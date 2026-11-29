package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import org.springframework.stereotype.Service;

/**
 * Exports a conversation as a valid OpenAI Chat Completions request body (model + messages
 * + settings), so the same conversation can be replayed against an OpenAI-compatible API.
 */
@Service
public class ConversationExportService {

    private final ConversationService conversationService;
    private final MiniChatGptProperties properties;

    public ConversationExportService(
            ConversationService conversationService,
            MiniChatGptProperties properties
    ) {
        this.conversationService = conversationService;
        this.properties = properties;
    }

    public Map<String, Object> exportChatCompletion(String conversationId) {
        ConversationView view = conversationService.getConversationViewOrThrow(conversationId);
        ConversationEntity conversation = view.conversation();
        ProjectEntity project = conversation.getProject();

        List<Map<String, Object>> messages = new ArrayList<>();
        if (project.getSystemPrompt() != null && !project.getSystemPrompt().isBlank()) {
            messages.add(new LinkedHashMap<>(Map.of("role", "system", "content", project.getSystemPrompt())));
        }
        for (MessageEntity message : view.activeMessages()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            String role = message.getRole();
            entry.put("role", role);
            if ("user".equals(role) && message.getMetadata() != null) {
                entry.put("content", message.getContent());
                // Preserve metadata (img_URL etc.) for user messages, mirroring PromptAssemblyService.
                entry.put("metadata", JsonSupport.asMap(message.getMetadata()));
            } else {
                entry.put("content", message.getContent());
            }
            if (!message.getToolCalls().isEmpty()) {
                entry.put("tool_calls", message.getToolCalls().stream()
                        .map(tool -> Map.of(
                                "id", tool.id(),
                                "type", tool.type(),
                                "function", Map.of("name", tool.function().name(), "arguments", tool.function().arguments())
                        ))
                        .toList());
            }
            messages.add(entry);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.chatModel());
        body.put("messages", messages);

        String reasoningEffort = properties.chatReasoningEffort();
        if (reasoningEffort != null && !reasoningEffort.isBlank()) {
            body.put("reasoning_effort", reasoningEffort);
        }

        // Embed conversation settings so the export stays a self-contained, replayable request.
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("title", conversation.getTitle());
        settings.put("project_name", project.getName());
        settings.put("provider", conversation.getProvider() != null ? conversation.getProvider() : properties.getProvider());
        settings.put("search_agent_enabled", conversation.isSearchAgentEnabled());
        settings.put("memory_scope", conversation.getMemoryScope().name());
        settings.put("automatic_memory_read", conversation.isAutomaticMemoryRead());
        settings.put("memory_write_enabled", conversation.isMemoryWriteEnabled());
        settings.put("favorite", conversation.isFavorite());
        settings.put("canvas_markdown", conversation.getCanvasMarkdown() == null ? "" : conversation.getCanvasMarkdown());
        if (!settings.isEmpty()) {
            body.put("metadata", settings);
        }
        return body;
    }
}

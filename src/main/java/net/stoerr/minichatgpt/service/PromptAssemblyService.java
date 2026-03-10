package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.stoerr.minichatgpt.dto.ChatRequestDto;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import org.springframework.stereotype.Service;

@Service
public class PromptAssemblyService {

    public List<Map<String, Object>> buildPrompt(
            ProjectEntity project,
            ConversationEntity conversation,
            List<MessageEntity> history,
            ChatRequestDto request,
            List<String> toolInstructions
    ) {
        List<Map<String, Object>> prompt = new ArrayList<>();
        if (project.getSystemPrompt() != null && !project.getSystemPrompt().isBlank()) {
            prompt.add(systemMessage(project.getSystemPrompt()));
        }
        if (request.speechSystemPrompt() != null && !request.speechSystemPrompt().isBlank()) {
            prompt.add(systemMessage(request.speechSystemPrompt()));
        }
        if (!toolInstructions.isEmpty()) {
            prompt.add(systemMessage(
                    "You have access to additional tools via function calls. Call the relevant tool(s) before responding whenever they could improve accuracy:\n- "
                            + String.join("\n- ", toolInstructions)
                            + "\nAlways prefer tool results over speculation."
            ));
        }
        if (conversation.getCanvasMarkdown() != null
                && !conversation.getCanvasMarkdown().isBlank()
                && !Boolean.FALSE.equals(request.canvasEnabled())) {
            prompt.add(systemMessage(
                    "Canvas (markdown). You can reference this document and update it via update_canvas if allowed. Do not repeat the canvas content unless the user asks for it:\n\n"
                            + conversation.getCanvasMarkdown()
            ));
        }
        for (MessageEntity message : history) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("role", message.getRole());
            payload.put("content", message.getContent());
            if (message.getToolCalls() != null && !message.getToolCalls().isEmpty()) {
                payload.put("tool_calls", message.getToolCalls());
            }
            if (message.getToolCallId() != null) {
                payload.put("tool_call_id", message.getToolCallId());
            }
            if (message.getToolName() != null) {
                payload.put("name", message.getToolName());
            }
            prompt.add(payload);
        }
        return prompt;
    }

    private Map<String, Object> systemMessage(String content) {
        return Map.of("role", "system", "content", content);
    }
}

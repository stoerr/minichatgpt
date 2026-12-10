package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.stoerr.minichatgpt.ai.OpenAiResponsesChatClient;
import net.stoerr.minichatgpt.dto.ChatRequestDto;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

/**
 * Builds Spring AI prompts from conversation state and request context.
 */
@Service
public class PromptAssemblyService {

    public List<Message> buildPrompt(
            ProjectEntity project,
            ConversationEntity conversation,
            List<MessageEntity> history,
            ChatRequestDto request,
            List<Object> tools,
            String temporaryMemorySystemMessage
    ) {
        List<Message> prompt = new ArrayList<>();
        if (project.getSystemPrompt() != null && !project.getSystemPrompt().isBlank()) {
            prompt.add(new SystemMessage(project.getSystemPrompt()));
        }
        if (request.speechSystemPrompt() != null && !request.speechSystemPrompt().isBlank()) {
            prompt.add(new SystemMessage(request.speechSystemPrompt()));
        }
        if (!tools.isEmpty()) {
            prompt.add(new SystemMessage(
                    "You have access to additional tools via function calls. Call the relevant tool(s) before responding whenever they could improve accuracy. Always prefer tool results over speculation."
            ));
        }
        if (conversation.getCanvasMarkdown() != null
                && !conversation.getCanvasMarkdown().isBlank()
                && !Boolean.FALSE.equals(request.canvasEnabled())) {
            prompt.add(new SystemMessage(
                    "Canvas (markdown). You can reference this document and update it if allowed. Do not repeat the canvas content unless the user asks for it:\n\n"
                            + conversation.getCanvasMarkdown()
                ));
        }
        int memoryInsertionIndex = memoryInsertionIndex(history, temporaryMemorySystemMessage);
        for (int index = 0; index < history.size(); index += 1) {
            if (index == memoryInsertionIndex) {
                prompt.add(new SystemMessage(temporaryMemorySystemMessage));
            }
            prompt.add(toMessage(history.get(index)));
        }
        if (memoryInsertionIndex == history.size()) {
            prompt.add(new SystemMessage(temporaryMemorySystemMessage));
        }
        return prompt;
    }

    private int memoryInsertionIndex(List<MessageEntity> history, String temporaryMemorySystemMessage) {
        if (temporaryMemorySystemMessage == null || temporaryMemorySystemMessage.isBlank()) {
            return -1;
        }
        for (int index = history.size() - 1; index >= 0; index -= 1) {
            if ("user".equals(history.get(index).getRole())) {
                return index;
            }
        }
        return history.size();
    }

    private Map<String, Object> assistantProperties(MessageEntity message) {
        Map<String, Object> properties = new HashMap<>(JsonSupport.asMap(message.getMetadata()));
        if (message.getReasoningItems() != null && !message.getReasoningItems().isBlank()) {
            properties.put(OpenAiResponsesChatClient.REPLAY_OUTPUT_ITEMS, message.getReasoningItems());
        }
        return properties;
    }

    private Message toMessage(MessageEntity message) {
        return switch (message.getRole()) {
            case "system" -> new SystemMessage(message.getContent());
            case "user" -> UserMessage.builder()
                    .text(message.getContent())
                    .metadata(JsonSupport.asMap(message.getMetadata()))
                    .build();
            case "assistant" -> AssistantMessage.builder()
                    .content(message.getContent())
                    .properties(assistantProperties(message))
                    .toolCalls(message.getToolCalls().stream()
                            .map(tool -> new AssistantMessage.ToolCall(
                                    tool.id(),
                                    tool.type(),
                                    tool.function().name(),
                                    tool.function().arguments()
                            ))
                            .toList())
                    .build();
            case "tool" -> ToolResponseMessage.builder()
                    .responses(List.of(new ToolResponseMessage.ToolResponse(
                            message.getToolCallId(),
                            message.getToolName(),
                            message.getContent()
                    )))
                    .metadata(JsonSupport.asMap(message.getMetadata()))
                    .build();
            default -> new UserMessage(message.getContent());
        };
    }
}

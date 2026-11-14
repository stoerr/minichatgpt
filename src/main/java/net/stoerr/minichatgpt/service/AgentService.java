package net.stoerr.minichatgpt.service;

import io.micrometer.observation.ObservationRegistry;
import java.util.ArrayList;
import java.util.List;
import net.stoerr.minichatgpt.dto.AgentMessageDto;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.stereotype.Service;

/**
 * Service for analyzing conversations with AI agents.
 */
@Service
public class AgentService {

    private final OpenAiApi openAiApi;
    private final String model;
    private final ObservationRegistry observationRegistry;
    private final ModelLoggingService modelLoggingService;

    public AgentService(OpenAiChatModel chatModel,
            @org.springframework.beans.factory.annotation.Qualifier("openAiChatApi") OpenAiApi openAiApi,
            ObservationRegistry observationRegistry,
            ModelLoggingService modelLoggingService) {
        this.openAiApi = openAiApi;
        this.model = chatModel.getDefaultOptions().getModel();
        this.observationRegistry = observationRegistry;
        this.modelLoggingService = modelLoggingService;
    }

    /**
     * Analyze a conversation with a specialized system prompt.
     * Returns the agent's response, or empty string if analysis failed.
     */
    public String analyze(List<AgentMessageDto> messages, String systemPrompt, String projectSystemPrompt,
            String canvasMarkdown) {
        List<Message> springMessages = buildSpringMessages(messages, systemPrompt, projectSystemPrompt, canvasMarkdown);

        // Create a fresh model without tool-related defaults
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(model)
                .build();
        OpenAiChatModel agentModel = new OpenAiChatModel(openAiApi, options,
            org.springframework.ai.model.tool.ToolCallingManager.builder().build(),
            org.springframework.ai.retry.RetryUtils.DEFAULT_RETRY_TEMPLATE, observationRegistry);

        Prompt prompt = new Prompt(springMessages);
        modelLoggingService.logJson(ModelLoggingService.Type.AGENT, JsonSupport.write(java.util.Map.of(
                "type", "agent",
                "direction", "request",
                "model", model,
                "system_prompt", String.valueOf(systemPrompt),
                "messages", messages
        )));
        try {
            String reply = agentModel.call(prompt).getResult().getOutput().getText();
            String trimmed = reply == null ? "" : reply.trim();
            modelLoggingService.logJson(ModelLoggingService.Type.AGENT, JsonSupport.write(java.util.Map.of(
                    "type", "agent",
                    "direction", "response",
                    "model", model,
                    "reply", trimmed
            )));
            return trimmed;
        } catch (RuntimeException exception) {
            modelLoggingService.logJson(ModelLoggingService.Type.AGENT, JsonSupport.write(java.util.Map.of(
                    "type", "agent",
                    "direction", "error",
                    "model", model,
                    "error", exception.getClass().getName(),
                    "message", String.valueOf(exception.getMessage())
            )));
            throw exception;
        }
    }

    /**
     * Builds the agent prompt messages. The agent's specialized role prompt is the system message; the project
     * system prompt and the conversation canvas are sent as user messages, before the conversation, so the agent
     * receives the shared project context without it being treated as a system directive.
     */
    List<Message> buildSpringMessages(List<AgentMessageDto> messages, String systemPrompt, String projectSystemPrompt,
            String canvasMarkdown) {
        List<Message> springMessages = new ArrayList<>();
        springMessages.add(new SystemMessage(systemPrompt));
        if (projectSystemPrompt != null && !projectSystemPrompt.isBlank()) {
            springMessages.add(new UserMessage(projectSystemPrompt));
        }
        if (canvasMarkdown != null && !canvasMarkdown.isBlank()) {
            springMessages.add(new UserMessage(
                    "Canvas (markdown). You can reference this document. Do not repeat the canvas content unless the user asks for it:\n\n"
                            + canvasMarkdown
            ));
        }

        for (var msg : messages) {
            if ("user".equals(msg.role())) {
                springMessages.add(new UserMessage(msg.content()));
            } else {
                springMessages.add(new AssistantMessage(msg.content()));
            }
        }
        return springMessages;
    }
}

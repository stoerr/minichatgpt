package net.stoerr.minichatgpt.service;

import io.micrometer.observation.ObservationRegistry;
import java.util.ArrayList;
import java.util.List;
import net.stoerr.minichatgpt.dto.AdvisorMessageDto;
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
 * Service for analyzing conversations with AI advisors.
 */
@Service
public class AdvisorService {

    private final OpenAiApi openAiApi;
    private final String model;
    private final ObservationRegistry observationRegistry;
    private final ModelLoggingService modelLoggingService;

    public AdvisorService(OpenAiChatModel chatModel,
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
     * Returns the advisor's response, or empty string if analysis failed.
     */
    public String analyze(List<AdvisorMessageDto> messages, String systemPrompt, String projectSystemPrompt,
            String canvasMarkdown) {
        List<Message> springMessages = buildSpringMessages(messages, systemPrompt, projectSystemPrompt, canvasMarkdown);

        // Create a fresh model without tool-related defaults
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(model)
                .build();
        OpenAiChatModel advisorModel = new OpenAiChatModel(openAiApi, options,
            org.springframework.ai.model.tool.ToolCallingManager.builder().build(),
            org.springframework.ai.retry.RetryUtils.DEFAULT_RETRY_TEMPLATE, observationRegistry);

        Prompt prompt = new Prompt(springMessages);
        modelLoggingService.logJson(ModelLoggingService.Type.ADVISOR, JsonSupport.write(java.util.Map.of(
                "type", "advisor",
                "direction", "request",
                "model", model,
                "advisor_prompt", String.valueOf(systemPrompt),
                "messages", messages
        )));
        try {
            String reply = advisorModel.call(prompt).getResult().getOutput().getText();
            String trimmed = reply == null ? "" : reply.trim();
            modelLoggingService.logJson(ModelLoggingService.Type.ADVISOR, JsonSupport.write(java.util.Map.of(
                    "type", "advisor",
                    "direction", "response",
                    "model", model,
                    "reply", trimmed
            )));
            return trimmed;
        } catch (RuntimeException exception) {
            modelLoggingService.logJson(ModelLoggingService.Type.ADVISOR, JsonSupport.write(java.util.Map.of(
                    "type", "advisor",
                    "direction", "error",
                    "model", model,
                    "error", exception.getClass().getName(),
                    "message", String.valueOf(exception.getMessage())
            )));
            throw exception;
        }
    }

    /**
     * Builds the advisor prompt messages with a stable prefix for prompt caching: project system prompt and canvas
     * (system messages) first, then the conversation, and finally the advisor prompt as the last user message.
     */
    List<Message> buildSpringMessages(List<AdvisorMessageDto> messages, String systemPrompt, String projectSystemPrompt,
            String canvasMarkdown) {
        List<Message> springMessages = new ArrayList<>();
        if (projectSystemPrompt != null && !projectSystemPrompt.isBlank()) {
            springMessages.add(new SystemMessage(projectSystemPrompt));
        }
        if (canvasMarkdown != null && !canvasMarkdown.isBlank()) {
            springMessages.add(new SystemMessage(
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
        springMessages.add(new UserMessage(systemPrompt));
        return springMessages;
    }
}

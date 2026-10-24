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

    public AgentService(OpenAiChatModel chatModel, OpenAiApi openAiApi, ObservationRegistry observationRegistry) {
        this.openAiApi = openAiApi;
        this.model = chatModel.getDefaultOptions().getModel();
        this.observationRegistry = observationRegistry;
    }

    /**
     * Analyze a conversation with a specialized system prompt.
     * Returns the agent's response, or empty string if analysis failed.
     */
    public String analyze(List<AgentMessageDto> messages, String systemPrompt, String projectSystemPrompt) {
        List<Message> springMessages = new ArrayList<>();
        // The agent's specialized role prompt is the system message; the project
        // system prompt is sent as the first user message, before the conversation,
        // so the agent receives the shared project context without it being treated
        // as a system directive.
        springMessages.add(new SystemMessage(systemPrompt));
        if (projectSystemPrompt != null && !projectSystemPrompt.isBlank()) {
            springMessages.add(new UserMessage(projectSystemPrompt));
        }

        for (var msg : messages) {
            if ("user".equals(msg.role())) {
                springMessages.add(new UserMessage(msg.content()));
            } else {
                springMessages.add(new AssistantMessage(msg.content()));
            }
        }

        // Create a fresh model without tool-related defaults
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(model)
                .build();
        OpenAiChatModel agentModel = new OpenAiChatModel(openAiApi, options,
            org.springframework.ai.model.tool.ToolCallingManager.builder().build(),
            org.springframework.ai.retry.RetryUtils.DEFAULT_RETRY_TEMPLATE, observationRegistry);

        Prompt prompt = new Prompt(springMessages);
        String reply = agentModel.call(prompt).getResult().getOutput().getText();
        return reply == null ? "" : reply.trim();
    }
}

package net.stoerr.minichatgpt.ai;

import java.util.List;
import net.stoerr.minichatgpt.dto.TokenUsage;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.util.StringUtils;

/**
 * Spring AI chat client used for the main assistant conversation flow.
 */
public class SpringAiChatClient implements ChatClientFacade {

    private final ChatClient chatClient;
    private final String model;
    private final String reasoningEffort;

    public SpringAiChatClient(OpenAiChatModel chatModel, String model, String reasoningEffort) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.model = model;
        this.reasoningEffort = reasoningEffort;
    }

    @Override
    public GenerationResult generateReply(Prompt prompt, List<Object> toolObjects) {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(model)
                .reasoningEffort(StringUtils.hasText(reasoningEffort) ? reasoningEffort : null)
                .internalToolExecutionEnabled(true)
                .parallelToolCalls(true)
                .build();
        Prompt requestPrompt = new Prompt(prompt.getInstructions(), options);
        ChatClient.ChatClientRequestSpec request = chatClient.prompt(requestPrompt);
        if (toolObjects != null && !toolObjects.isEmpty()) {
            request = request.tools(toolObjects.toArray());
        }
        ChatResponse response = request.call().chatResponse();
        String content = response != null && response.getResult() != null
                ? response.getResult().getOutput().getText() : "";
        return new GenerationResult(content == null ? "" : content, usageOf(response));
    }

    private TokenUsage usageOf(ChatResponse response) {
        Usage usage = response == null || response.getMetadata() == null ? null : response.getMetadata().getUsage();
        if (usage == null) {
            return new TokenUsage(null, null, null);
        }
        Integer prompt = usage.getPromptTokens();
        Integer completion = usage.getCompletionTokens();
        Integer total = usage.getTotalTokens();
        return new TokenUsage(prompt == null ? null : prompt.longValue(),
                completion == null ? null : completion.longValue(),
                total == null ? null : total.longValue());
    }
}

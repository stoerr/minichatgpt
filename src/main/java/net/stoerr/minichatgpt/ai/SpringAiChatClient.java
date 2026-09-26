package net.stoerr.minichatgpt.ai;

import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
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
    public String generateReply(Prompt prompt, List<Object> toolObjects) {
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
        String content = request.call().content();
        return content == null ? "" : content;
    }
}

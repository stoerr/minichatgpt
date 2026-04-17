package net.stoerr.minichatgpt.ai;

import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

/**
 * Spring AI chat client used for the main assistant conversation flow.
 */
public class SpringAiChatClient implements ChatClientFacade {

    private final ChatClient chatClient;
    private final String model;

    public SpringAiChatClient(OpenAiChatModel chatModel, String model) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.model = model;
    }

    @Override
    public String generateReply(Prompt prompt, List<Object> toolObjects) {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(model)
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

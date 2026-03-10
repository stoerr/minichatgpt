package net.stoerr.minichatgpt.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

public class OpenAiSearchAgentClient implements SearchAgentClient {

    private final ChatClient chatClient;
    private final OpenAiChatOptions options;

    public OpenAiSearchAgentClient(OpenAiChatModel chatModel, OpenAiChatOptions options) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.options = options;
    }

    @Override
    public boolean isConfigured() {
        return true;
    }

    @Override
    public String search(String task) {
        String content = chatClient.prompt()
                .system("You are a web research agent. Use web search to answer the task accurately and concisely. Cite concrete findings in prose when available.")
                .user(task)
                .options(options)
                .call()
                .content();
        return content == null ? "" : content;
    }
}

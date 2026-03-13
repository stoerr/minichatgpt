package net.stoerr.minichatgpt.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

/**
 * Spring AI implementation of the document summarizer.
 */
public class SpringAiDocumentSummarizer implements DocumentSummarizer {

    private final ChatClient chatClient;
    private final String model;

    public SpringAiDocumentSummarizer(OpenAiChatModel chatModel, String model) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.model = model;
    }

    @Override
    public String summarize(String text) {
        String content = chatClient.prompt()
                .system("Summarize the document in 1-3 concise sentences. Return only the summary.")
                .user(text == null ? "" : text)
                .options(OpenAiChatOptions.builder().model(model).temperature(0.2).build())
                .call()
                .content();
        return content == null ? "" : content.strip();
    }
}

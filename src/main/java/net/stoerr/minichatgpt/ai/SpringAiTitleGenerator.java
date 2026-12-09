package net.stoerr.minichatgpt.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

/**
 * Spring AI implementation of the chat title generator.
 */
public class SpringAiTitleGenerator implements TitleGenerator {

    private static final Logger LOG = LoggerFactory.getLogger(SpringAiTitleGenerator.class);
    private static final int MAX_EXCERPT_CHARS = 2000;
    private static final int MAX_TITLE_CHARS = 100;

    private final ChatClient chatClient;
    private final String model;

    public SpringAiTitleGenerator(OpenAiChatModel chatModel, String model) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.model = model;
    }

    @Override
    public String generateTitle(String userMessage, String assistantReply) {
        try {
            String content = chatClient.prompt()
                    .system("Print a very short title for the chat that easily identifies the intention visible in this chat. "
                            + "The title should have at most 30 characters if possible, and does not need to be correct language use. "
                            + "It should be in the same language as the chat, though. "
                            + "Return only the title, without quotes or trailing punctuation.")
                    .user("User message:\n" + excerpt(userMessage) + "\n\nAssistant reply:\n" + excerpt(assistantReply))
                    .options(OpenAiChatOptions.builder().model(model).build())
                    .call()
                    .content();
            return sanitize(content);
        } catch (RuntimeException exception) {
            LOG.error("Chat title generation failed, keeping fallback title", exception);
            return null;
        }
    }

    private static String excerpt(String text) {
        if (text == null) {
            return "";
        }
        String stripped = text.strip();
        return stripped.length() <= MAX_EXCERPT_CHARS ? stripped : stripped.substring(0, MAX_EXCERPT_CHARS);
    }

    private static String sanitize(String content) {
        if (content == null) {
            return null;
        }
        String title = content.strip().replaceAll("^[\"'“”‘’]+|[\"'“”‘’]+$", "").strip();
        title = title.lines().findFirst().orElse("").strip();
        if (title.isEmpty()) {
            return null;
        }
        return title.length() <= MAX_TITLE_CHARS ? title : title.substring(0, MAX_TITLE_CHARS).strip();
    }
}

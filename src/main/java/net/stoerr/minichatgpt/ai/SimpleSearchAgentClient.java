package net.stoerr.minichatgpt.ai;

import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class SimpleSearchAgentClient implements SearchAgentClient {

    private final MiniChatGptProperties properties;

    public SimpleSearchAgentClient(MiniChatGptProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean isConfigured() {
        return properties.getOpenai().getApiKey() != null && !properties.getOpenai().getApiKey().isBlank();
    }

    @Override
    public String search(String task) {
        return "search-results:" + task;
    }
}

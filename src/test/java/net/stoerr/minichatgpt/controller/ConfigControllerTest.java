package net.stoerr.minichatgpt.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.junit.jupiter.api.Test;

class ConfigControllerTest {

    @Test
    void reportsOpenAiWithChatCompletions() {
        MiniChatGptProperties properties = new MiniChatGptProperties();
        properties.getOpenai().setChatModel("gpt-4o");
        properties.getOpenai().setChatApi("chat-completions");

        Map<String, String> config = new ConfigController(properties).config();

        assertThat(config).containsEntry("provider", "openai")
                .containsEntry("chat_model", "gpt-4o")
                .containsEntry("chat_api", "chat-completions");
    }

    @Test
    void reportsAnthropicProviderAndChatCompletions() {
        MiniChatGptProperties properties = new MiniChatGptProperties();
        properties.setProvider("anthropic");
        properties.getAnthropic().setChatModel("claude-sonnet-5-5");

        Map<String, String> config = new ConfigController(properties).config();

        assertThat(config).containsEntry("provider", "anthropic")
                .containsEntry("chat_model", "claude-sonnet-5-5")
                .containsEntry("chat_api", "chat-completions")
                .containsEntry("base_url", "https://api.anthropic.com");
    }

    @Test
    void reportsOpenAiWithResponsesApi() {
        MiniChatGptProperties properties = new MiniChatGptProperties();
        properties.getOpenai().setChatModel("gpt-6-astra");
        properties.getOpenai().setChatApi("responses");

        Map<String, String> config = new ConfigController(properties).config();

        assertThat(config).containsEntry("provider", "openai")
                .containsEntry("chat_api", "responses");
    }

    @Test
    void exposesNoApiKeys() {
        MiniChatGptProperties properties = new MiniChatGptProperties();
        properties.getOpenai().setApiKey("openai-secret");
        properties.getAnthropic().setApiKey("anthropic-secret");

        Map<String, String> config = new ConfigController(properties).config();

        assertThat(config.values()).noneMatch(v -> v.contains("secret"));
        assertThat(config.keySet()).doesNotContain("api_key", "openai_api_key", "anthropic_api_key");
    }
}

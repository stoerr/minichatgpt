package net.stoerr.minichatgpt.controller;

import java.util.Map;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes read-only information about the active AI chat provider for display in the UI.
 * Never includes API keys.
 */
@RestController
public class ConfigController {

    private final MiniChatGptProperties properties;

    public ConfigController(MiniChatGptProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/api/config")
    public Map<String, String> config() {
        return Map.of(
            "provider", properties.useAnthropic() ? "anthropic" : "openai",
            "chat_model", properties.chatModel(),
            "chat_api", properties.chatUseResponsesApi() ? "responses" : "chat-completions",
            "base_url", StringUtils.hasText(properties.chatBaseUrl()) ? properties.chatBaseUrl() : ""
        );
    }
}

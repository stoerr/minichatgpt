package net.stoerr.minichatgpt.ai;

import io.micrometer.observation.ObservationRegistry;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/**
 * Builds chat clients for the provider requested by the browser settings (OpenAI or Anthropic's
 * OpenAI-compatible chat endpoint). API keys always come from the server-side minichatgpt.conf /
 * environment — never from the browser. Only the main chat uses a per-request provider selection;
 * document summarization and advisor analysis keep the server-default provider.
 */
@Service
public class ChatCompletionClientFactory {

    private final MiniChatGptProperties properties;
    private final ObservationRegistry observationRegistry;
    private final RestClient.Builder restClientBuilder;
    private final ObjectMapper objectMapper;
    private final ModelLoggingService modelLoggingService;

    public ChatCompletionClientFactory(MiniChatGptProperties properties, ObservationRegistry observationRegistry,
            RestClient.Builder restClientBuilder, ObjectMapper objectMapper, ModelLoggingService modelLoggingService) {
        this.properties = properties;
        this.observationRegistry = observationRegistry;
        this.restClientBuilder = restClientBuilder;
        this.objectMapper = objectMapper;
        this.modelLoggingService = modelLoggingService;
    }

    /**
     * Build a chat client for the given provider ("openai" or "anthropic"). Returns null when an
     * explicit provider is requested but its API key is not configured on the server.
     */
    public ChatClientFacade clientFor(String provider) {
        boolean anthropic = "anthropic".equalsIgnoreCase(provider != null ? provider.trim() : "");
        if (!anthropic && !"openai".equalsIgnoreCase(provider != null ? provider.trim() : "")) {
            return null; // unknown / "auto" — caller falls back to the server-default client
        }

        MiniChatGptProperties.OpenAi openAi = properties.getOpenai();
        MiniChatGptProperties.Anthropic anthropicCfg = properties.getAnthropic();

        String apiKey = anthropic ? anthropicCfg.getApiKey() : openAi.getApiKey();
        String model = anthropic ? anthropicCfg.getChatModel() : openAi.getChatModel();
        String reasoningEffort = anthropic ? anthropicCfg.getReasoningEffort() : openAi.getReasoningEffort();

        if (!StringUtils.hasText(apiKey)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "API key for provider " + (anthropic ? "anthropic" : "openai")
                            + " is not configured in minichatgpt.conf");
        }

        // OpenAI models that need reasoning (function tools + reasoning effort) require the Responses
        // API; Anthropic's compatible endpoint only supports chat completions.
        if (!anthropic && openAi.useResponsesApi()) {
            String baseUrl = StringUtils.hasText(openAi.getBaseUrl()) ? openAi.getBaseUrl() : "https://api.openai.com";
            RestClient client = restClientBuilder.clone().baseUrl(baseUrl)
                    .defaultHeaders(headers -> headers.setBearerAuth(apiKey)).build();
            return new OpenAiResponsesChatClient(client, objectMapper, modelLoggingService, model, reasoningEffort);
        }

        OpenAiApi.Builder apiBuilder = OpenAiApi.builder().apiKey(apiKey);
        String baseUrl = anthropic ? anthropicCfg.getBaseUrl() : openAi.getBaseUrl();
        if (StringUtils.hasText(baseUrl)) {
            apiBuilder.baseUrl(baseUrl);
        }
        OpenAiApi api = apiBuilder.build();

        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(model)
                .internalToolExecutionEnabled(true)
                .parallelToolCalls(true)
                .build();
        OpenAiChatModel chatModel = new OpenAiChatModel(api, options,
                org.springframework.ai.model.tool.ToolCallingManager.builder().build(),
                RetryUtils.DEFAULT_RETRY_TEMPLATE, observationRegistry);
        return new SpringAiChatClient(chatModel, model, reasoningEffort);
    }
}

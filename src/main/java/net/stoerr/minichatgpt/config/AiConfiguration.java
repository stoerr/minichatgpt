package net.stoerr.minichatgpt.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.ObservationRegistry;
import net.stoerr.minichatgpt.ai.ChatClientFacade;
import net.stoerr.minichatgpt.ai.DocumentSummarizer;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.ai.OpenAiResponsesSearchAgentClient;
import net.stoerr.minichatgpt.ai.OpenAiResponsesChatClient;
import net.stoerr.minichatgpt.ai.OpenAiSpeechTranscriptionService;
import net.stoerr.minichatgpt.ai.OpenAiTextToSpeechService;
import net.stoerr.minichatgpt.ai.SearchAgentClient;
import net.stoerr.minichatgpt.ai.SpringAiChatClient;
import net.stoerr.minichatgpt.ai.SpringAiDocumentSummarizer;
import net.stoerr.minichatgpt.ai.SpringAiEmbeddingService;
import net.stoerr.minichatgpt.ai.SpringAiTitleGenerator;
import net.stoerr.minichatgpt.ai.TitleGenerator;
import net.stoerr.minichatgpt.ai.SpeechTranscriptionService;
import net.stoerr.minichatgpt.ai.TextToSpeechService;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.springframework.ai.openai.OpenAiAudioSpeechModel;
import org.springframework.ai.openai.OpenAiAudioSpeechOptions;
import org.springframework.ai.openai.OpenAiAudioTranscriptionModel;
import org.springframework.ai.openai.OpenAiAudioTranscriptionOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.openai.api.OpenAiAudioApi;
import org.springframework.ai.openai.api.OpenAiAudioApi.SpeechRequest.AudioResponseFormat;
import org.springframework.ai.openai.api.OpenAiAudioApi.TranscriptResponseFormat;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Creates the OpenAI and Spring AI beans used by the application.
 */
@Configuration
public class AiConfiguration {

    /** OpenAI aux API for embeddings — always OpenAI, independent of the chat provider. */
    @Bean
    OpenAiApi openAiApi(MiniChatGptProperties properties) {
        MiniChatGptProperties.OpenAi openAi = properties.getOpenai();
        requireApiKey(openAi, "OPENAI_API_KEY must be configured");
        OpenAiApi.Builder builder = OpenAiApi.builder().apiKey(openAi.getApiKey());
        if (StringUtils.hasText(openAi.getBaseUrl())) {
            builder.baseUrl(openAi.getBaseUrl());
        }
        return builder.build();
    }

    /** Provider-aware OpenAI-compatible chat API: OpenAI, or Anthropic's OpenAI-compatible chat endpoint. */
    @Bean
    @ConditionalOnMissingBean(name = "openAiChatApi")
    OpenAiApi openAiChatApi(MiniChatGptProperties properties) {
        if (!StringUtils.hasText(properties.chatApiKey())) {
            throw new IllegalStateException(properties.useAnthropic()
                    ? "ANTHROPIC_API_KEY must be configured when CHAT_PROVIDER=anthropic"
                    : "OPENAI_API_KEY must be configured");
        }
        OpenAiApi.Builder builder = OpenAiApi.builder().apiKey(properties.chatApiKey());
        if (StringUtils.hasText(properties.chatBaseUrl())) {
            builder.baseUrl(properties.chatBaseUrl());
        }
        return builder.build();
    }

    @Bean
    OpenAiAudioApi openAiAudioApi(MiniChatGptProperties properties) {
        MiniChatGptProperties.OpenAi openAi = properties.getOpenai();
        requireApiKey(openAi, "OPENAI_API_KEY must be configured");
        OpenAiAudioApi.Builder builder = OpenAiAudioApi.builder().apiKey(openAi.getApiKey());
        if (StringUtils.hasText(openAi.getBaseUrl())) {
            builder.baseUrl(openAi.getBaseUrl());
        }
        return builder.build();
    }

    @Bean
    OpenAiChatModel openAiChatModel(@org.springframework.beans.factory.annotation.Qualifier("openAiChatApi") OpenAiApi openAiChatApi,
            MiniChatGptProperties properties, ObservationRegistry observationRegistry) {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(properties.chatModel())
                .internalToolExecutionEnabled(true)
                .parallelToolCalls(true)
                .build();
        return new OpenAiChatModel(openAiChatApi, options, org.springframework.ai.model.tool.ToolCallingManager.builder().build(),
                org.springframework.ai.retry.RetryUtils.DEFAULT_RETRY_TEMPLATE, observationRegistry);
    }

    @Bean
    @ConditionalOnMissingBean(ChatClientFacade.class)
    ChatClientFacade chatClientFacade(OpenAiChatModel openAiChatModel, MiniChatGptProperties properties,
            RestClient.Builder restClientBuilder, ObjectMapper objectMapper, ModelLoggingService logging) {
        if (properties.chatUseResponsesApi()) {
            return new OpenAiResponsesChatClient(openAiResponsesRestClient(restClientBuilder, properties), objectMapper, logging,
                    properties.getOpenai().getChatModel(), properties.getOpenai().getReasoningEffort());
        }
        return new SpringAiChatClient(openAiChatModel, properties.chatModel(), properties.chatReasoningEffort());
    }

    @Bean
    @ConditionalOnMissingBean(EmbeddingService.class)
    EmbeddingService embeddingService(OpenAiApi openAiApi, MiniChatGptProperties properties, ObservationRegistry observationRegistry,
            ModelLoggingService modelLoggingService) {
        OpenAiEmbeddingModel model = new OpenAiEmbeddingModel(
                openAiApi,
                org.springframework.ai.document.MetadataMode.EMBED,
                OpenAiEmbeddingOptions.builder().model(properties.getOpenai().getEmbeddingModel()).build(),
                org.springframework.ai.retry.RetryUtils.DEFAULT_RETRY_TEMPLATE,
                observationRegistry
        );
        return new SpringAiEmbeddingService(model, modelLoggingService);
    }

    @Bean
    @ConditionalOnMissingBean(DocumentSummarizer.class)
    DocumentSummarizer documentSummarizer(@org.springframework.beans.factory.annotation.Qualifier("openAiChatApi") OpenAiApi openAiChatApi,
            MiniChatGptProperties properties, ObservationRegistry observationRegistry) {
        return new SpringAiDocumentSummarizer(plainChatModel(openAiChatApi, observationRegistry), properties.chatSummarizerModel());
    }

    @Bean
    @ConditionalOnMissingBean(TitleGenerator.class)
    TitleGenerator titleGenerator(@org.springframework.beans.factory.annotation.Qualifier("openAiChatApi") OpenAiApi openAiChatApi,
            MiniChatGptProperties properties, ObservationRegistry observationRegistry) {
        return new SpringAiTitleGenerator(plainChatModel(openAiChatApi, observationRegistry), properties.chatSummarizerModel());
    }

    /**
     * Chat model for single-shot auxiliary calls (summaries, titles). Deliberately without the main chat model's
     * tool defaults: OpenAI rejects {@code parallel_tool_calls} when no tools are sent.
     */
    private static OpenAiChatModel plainChatModel(OpenAiApi openAiChatApi, ObservationRegistry observationRegistry) {
        return new OpenAiChatModel(openAiChatApi, OpenAiChatOptions.builder().build(),
                org.springframework.ai.model.tool.ToolCallingManager.builder().build(),
                org.springframework.ai.retry.RetryUtils.DEFAULT_RETRY_TEMPLATE, observationRegistry);
    }

    @Bean
    @ConditionalOnMissingBean(SpeechTranscriptionService.class)
    SpeechTranscriptionService speechTranscriptionService(OpenAiAudioApi openAiAudioApi, MiniChatGptProperties properties) {
        OpenAiAudioTranscriptionOptions options = OpenAiAudioTranscriptionOptions.builder()
                .model(properties.getOpenai().getTranscriptionModel())
                .responseFormat(TranscriptResponseFormat.TEXT)
                .temperature(0f)
                .build();
        return new OpenAiSpeechTranscriptionService(new OpenAiAudioTranscriptionModel(openAiAudioApi, options));
    }

    @Bean
    @ConditionalOnMissingBean(TextToSpeechService.class)
    TextToSpeechService textToSpeechService(OpenAiAudioApi openAiAudioApi, MiniChatGptProperties properties) {
        OpenAiAudioSpeechOptions options = OpenAiAudioSpeechOptions.builder()
                .model(properties.getOpenai().getTtsModel())
                .voice(properties.getOpenai().getTtsVoice())
                .responseFormat(audioResponseFormat(properties.getOpenai().getTtsFormat()))
                .speed(1.0)
                .build();
        return new OpenAiTextToSpeechService(new OpenAiAudioSpeechModel(openAiAudioApi, options), properties.getOpenai().getTtsFormat());
    }

    @Bean
    @ConditionalOnMissingBean(SearchAgentClient.class)
    SearchAgentClient searchAgentClient(RestClient.Builder restClientBuilder, ObjectMapper objectMapper,
            MiniChatGptProperties properties, ModelLoggingService modelLoggingService) {
        return new OpenAiResponsesSearchAgentClient(openAiResponsesRestClient(restClientBuilder, properties), objectMapper,
                modelLoggingService, properties.getOpenai().getSearchModel());
    }

    private RestClient openAiResponsesRestClient(RestClient.Builder restClientBuilder, MiniChatGptProperties properties) {
        String baseUrl = StringUtils.hasText(properties.getOpenai().getBaseUrl()) ? properties.getOpenai().getBaseUrl() : "https://api.openai.com";
        return restClientBuilder.clone().baseUrl(baseUrl)
                .defaultHeaders(headers -> headers.setBearerAuth(properties.getOpenai().getApiKey())).build();
    }

    private void requireApiKey(MiniChatGptProperties.OpenAi openAi, String message) {
        if (!StringUtils.hasText(openAi.getApiKey())) {
            throw new IllegalStateException(message);
        }
    }

    private AudioResponseFormat audioResponseFormat(String format) {
        if (!StringUtils.hasText(format)) {
            return AudioResponseFormat.WAV;
        }
        return switch (format.toLowerCase()) {
            case "mp3" -> AudioResponseFormat.MP3;
            case "opus" -> AudioResponseFormat.OPUS;
            case "aac" -> AudioResponseFormat.AAC;
            case "flac" -> AudioResponseFormat.FLAC;
            case "wav" -> AudioResponseFormat.WAV;
            default -> AudioResponseFormat.WAV;
        };
    }
}

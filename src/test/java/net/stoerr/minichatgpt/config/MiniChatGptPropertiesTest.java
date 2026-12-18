package net.stoerr.minichatgpt.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class MiniChatGptPropertiesTest {

    @Test
    void loadsOpenAiSettingsFromLegacyConfigFile() throws Exception {
        Path configFile = Files.createTempFile("minichatgpt", ".conf");
        Files.writeString(configFile, """
                [openai]
                api_key = conf-key
                model = gpt-conf-chat
                reasoning_effort = high
                chat_api = responses
                summarizer_model = gpt-conf-summary
                search_model = gpt-conf-search
                embedding_model = text-embedding-conf
                transcription_model = gpt-conf-transcribe
                tts_model = gpt-conf-tts
                tts_voice = shimmer
                tts_format = mp3
                """);

        MiniChatGptProperties properties = new MiniChatGptProperties() {
            @Override
            Path resolveLegacyConfigPath() {
                return configFile;
            }
        };

        properties.loadLegacyConfigFile();

        assertThat(properties.getOpenai().getApiKey()).isEqualTo("conf-key");
        assertThat(properties.getOpenai().getChatModel()).isEqualTo("gpt-conf-chat");
        assertThat(properties.getOpenai().getReasoningEffort()).isEqualTo("high");
        assertThat(properties.getOpenai().getChatApi()).isEqualTo("responses");
        assertThat(properties.getOpenai().getSummarizerModel()).isEqualTo("gpt-conf-summary");
        assertThat(properties.getOpenai().getSearchModel()).isEqualTo("gpt-conf-search");
        assertThat(properties.getOpenai().getEmbeddingModel()).isEqualTo("text-embedding-conf");
        assertThat(properties.getOpenai().getTranscriptionModel()).isEqualTo("gpt-conf-transcribe");
        assertThat(properties.getOpenai().getTtsModel()).isEqualTo("gpt-conf-tts");
        assertThat(properties.getOpenai().getTtsVoice()).isEqualTo("shimmer");
        assertThat(properties.getOpenai().getTtsFormat()).isEqualTo("mp3");
    }

    @Test
    void keepsExplicitValuesOverLegacyConfigFile() throws Exception {
        Path configFile = Files.createTempFile("minichatgpt", ".conf");
        Files.writeString(configFile, """
                [openai]
                model = gpt-conf-chat
                chat_api = responses
                summarizer_model = gpt-conf-summary
                """);

        MiniChatGptProperties properties = new MiniChatGptProperties() {
            @Override
            Path resolveLegacyConfigPath() {
                return configFile;
            }
        };
        properties.getOpenai().setChatModel("gpt-explicit-chat");
        properties.getOpenai().setChatApi("chat-completions");
        properties.getOpenai().setSummarizerModel("gpt-explicit-summary");

        properties.loadLegacyConfigFile();

        assertThat(properties.getOpenai().getChatModel()).isEqualTo("gpt-explicit-chat");
        assertThat(properties.getOpenai().getChatApi()).isEqualTo("chat-completions");
        assertThat(properties.getOpenai().getSummarizerModel()).isEqualTo("gpt-explicit-summary");
    }

    @Test
    void loadsAccessTokensFromLegacyConfigFile() throws Exception {
        Path configFile = Files.createTempFile("minichatgpt", ".conf");
        Files.writeString(configFile, """
                [auth]
                token = conf-app-token

                [sync]
                token = conf-sync-token
                """);

        MiniChatGptProperties properties = new MiniChatGptProperties() {
            @Override
            Path resolveLegacyConfigPath() {
                return configFile;
            }
        };

        properties.loadLegacyConfigFile();

        assertThat(properties.getAuth().getToken()).isEqualTo("conf-app-token");
        assertThat(properties.getSync().getToken()).isEqualTo("conf-sync-token");
    }

    @Test
    void keepsExplicitAccessTokensOverLegacyConfigFile() throws Exception {
        Path configFile = Files.createTempFile("minichatgpt", ".conf");
        Files.writeString(configFile, """
                [auth]
                token = conf-app-token

                [sync]
                token = conf-sync-token
                """);

        MiniChatGptProperties properties = new MiniChatGptProperties() {
            @Override
            Path resolveLegacyConfigPath() {
                return configFile;
            }
        };
        properties.getAuth().setToken("env-app-token");
        properties.getSync().setToken("env-sync-token");

        properties.loadLegacyConfigFile();

        assertThat(properties.getAuth().getToken()).isEqualTo("env-app-token");
        assertThat(properties.getSync().getToken()).isEqualTo("env-sync-token");
    }

    @Test
    void providerHelpersDefaultToOpenAi() {
        MiniChatGptProperties properties = new MiniChatGptProperties();
        properties.getOpenai().setApiKey("oa-key");
        properties.getOpenai().setChatModel("gpt-4o");
        properties.getOpenai().setBaseUrl("https://api.openai.com");
        properties.getOpenai().setReasoningEffort("high");
        properties.getOpenai().setSummarizerModel("gpt-4o-mini");

        assertThat(properties.useAnthropic()).isFalse();
        assertThat(properties.chatApiKey()).isEqualTo("oa-key");
        assertThat(properties.chatBaseUrl()).isEqualTo("https://api.openai.com");
        assertThat(properties.chatModel()).isEqualTo("gpt-4o");
        assertThat(properties.chatReasoningEffort()).isEqualTo("high");
        assertThat(properties.chatSummarizerModel()).isEqualTo("gpt-4o-mini");
    }

    @Test
    void providerHelpersFollowAnthropicWhenSelected() {
        MiniChatGptProperties properties = new MiniChatGptProperties();
        properties.getAnthropic().setApiKey("anthropic-key");
        properties.getAnthropic().setBaseUrl("https://api.anthropic.com");
        properties.getAnthropic().setChatModel("claude-sonnet-5-5");
        properties.getAnthropic().setReasoningEffort("medium");
        properties.setProvider("anthropic");

        assertThat(properties.useAnthropic()).isTrue();
        assertThat(properties.chatApiKey()).isEqualTo("anthropic-key");
        assertThat(properties.chatBaseUrl()).isEqualTo("https://api.anthropic.com");
        assertThat(properties.chatModel()).isEqualTo("claude-sonnet-5-5");
        assertThat(properties.chatReasoningEffort()).isEqualTo("medium");
        assertThat(properties.chatSummarizerModel()).isEqualTo("claude-sonnet-5-5");
        // Anthropic's compatible endpoint only supports chat completions.
        assertThat(properties.chatUseResponsesApi()).isFalse();
    }

    @Test
    void anthropicForcesChatCompletionsEvenWhenOpenAiWouldUseResponses() {
        MiniChatGptProperties properties = new MiniChatGptProperties();
        properties.getOpenai().setChatModel("gpt-6-astra");
        properties.getOpenai().setChatApi("responses");
        assertThat(properties.getOpenai().useResponsesApi()).isTrue();
        assertThat(properties.chatUseResponsesApi()).isTrue();

        properties.setProvider("anthropic");
        assertThat(properties.chatUseResponsesApi()).isFalse();
    }

    @Test
    void loadsAnthropicProviderFromLegacyConfigFile() throws Exception {
        Path configFile = Files.createTempFile("minichatgpt", ".conf");
        Files.writeString(configFile, """
                [general]
                provider = anthropic
                [anthropic]
                api_key = anthropic-conf-key
                base_url = https://api.anthropic.com
                chat_model = claude-conf-chat
                reasoning_effort = low
                """);

        MiniChatGptProperties properties = new MiniChatGptProperties() {
            @Override
            Path resolveLegacyConfigPath() {
                return configFile;
            }
        };

        properties.loadLegacyConfigFile();

        assertThat(properties.useAnthropic()).isTrue();
        assertThat(properties.getAnthropic().getApiKey()).isEqualTo("anthropic-conf-key");
        assertThat(properties.chatModel()).isEqualTo("claude-conf-chat");
        assertThat(properties.chatReasoningEffort()).isEqualTo("low");
    }

    @Test
    void routesAstraToResponsesAndAllowsExplicitOptInForOtherModels() {
        var settings = new MiniChatGptProperties.OpenAi();
        assertThat(settings.useResponsesApi()).isFalse();
        settings.setChatModel("gpt-6-astra");
        assertThat(settings.useResponsesApi()).isTrue();
        settings.setChatModel("gpt-6-astra-2026-09-01");
        assertThat(settings.useResponsesApi()).isTrue();
        settings.setChatApi("chat-completions");
        assertThatThrownBy(settings::useResponsesApi).hasMessageContaining("requires chat_api=responses");
        settings.setChatApi("auto");
        settings.setReasoningEffort("none");
        assertThatThrownBy(settings::useResponsesApi).hasMessageContaining("does not support reasoning_effort=none");
        settings.setChatModel("another-model");
        settings.setChatApi("responses");
        assertThat(settings.useResponsesApi()).isTrue();
        settings.setChatApi("typo");
        assertThatThrownBy(settings::useResponsesApi).hasMessageContaining("chat_api must be");
    }

    @Test
    void autoRoutesAllReasoningModelsToResponses() {
        var settings = new MiniChatGptProperties.OpenAi();
        for (String model : new String[] { "gpt-6-astra", "gpt-6-astra-2026-09-01",
                "gpt-6.2-sol-healthcare", "gpt-6-sol", "gpt-5.2-x", "o1", "o1-preview", "o3-mini", "o4-mini" }) {
            settings.setChatModel(model);
            settings.setChatApi("auto");
            assertThat(settings.useResponsesApi())
                    .as("model %s should be routed to Responses in auto mode", model)
                    .isTrue();
        }
        for (String model : new String[] { "gpt-4o-mini", "gpt-4o", "gpt-5.1", "another-model" }) {
            settings.setChatModel(model);
            settings.setChatApi("auto");
            assertThat(settings.useResponsesApi())
                    .as("model %s should stay on chat-completions in auto mode", model)
                    .isFalse();
        }
    }

    @Test
    void rejectsChatCompletionsForAnyReasoningModel() {
        var settings = new MiniChatGptProperties.OpenAi();
        settings.setChatModel("gpt-6.2-sol-healthcare");
        settings.setChatApi("chat-completions");
        assertThatThrownBy(settings::useResponsesApi)
                .hasMessageContaining("requires chat_api=responses");
    }
}

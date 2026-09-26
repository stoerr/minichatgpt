package net.stoerr.minichatgpt.config;

import static org.assertj.core.api.Assertions.assertThat;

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
                summarizer_model = gpt-conf-summary
                """);

        MiniChatGptProperties properties = new MiniChatGptProperties() {
            @Override
            Path resolveLegacyConfigPath() {
                return configFile;
            }
        };
        properties.getOpenai().setChatModel("gpt-explicit-chat");
        properties.getOpenai().setSummarizerModel("gpt-explicit-summary");

        properties.loadLegacyConfigFile();

        assertThat(properties.getOpenai().getChatModel()).isEqualTo("gpt-explicit-chat");
        assertThat(properties.getOpenai().getSummarizerModel()).isEqualTo("gpt-explicit-summary");
    }
}

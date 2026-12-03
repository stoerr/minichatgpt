package net.stoerr.minichatgpt.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.observation.ObservationRegistry;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.service.JsonSupport;
import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class ChatCompletionClientFactoryTest {

    private final ObservationRegistry observationRegistry = ObservationRegistry.create();

    private MiniChatGptProperties props() {
        return new MiniChatGptProperties();
    }

    private ChatCompletionClientFactory factory(MiniChatGptProperties properties) {
        return new ChatCompletionClientFactory(properties, observationRegistry,
                RestClient.builder(), JsonSupport.mapper(), new ModelLoggingService(new MiniChatGptProperties()));
    }

    @Test
    void buildsOpenAiClientFromMatchingConfKey() {
        MiniChatGptProperties properties = props();
        properties.getOpenai().setApiKey("sk-openai");
        properties.getOpenai().setChatModel("gpt-5.5");

        ChatCompletionClientFactory factory = factory(properties);
        ChatClientFacade facade = factory.clientFor("openai");

        assertThat(facade).isNotNull();
    }

    @Test
    void buildsAnthropicClientFromMatchingConfKey() {
        MiniChatGptProperties properties = props();
        properties.getAnthropic().setApiKey("sk-ant");
        properties.getAnthropic().setChatModel("claude-sonnet-5-5");

        ChatCompletionClientFactory factory = factory(properties);
        ChatClientFacade facade = factory.clientFor("anthropic");

        assertThat(facade).isNotNull();
    }

    @Test
    void returnsNullForAutoOrUnknownProvider() {
        ChatCompletionClientFactory factory = factory(props());

        assertThat(factory.clientFor("auto")).isNull();
        assertThat(factory.clientFor(null)).isNull();
        assertThat(factory.clientFor("some-other")).isNull();
    }

    @Test
    void throwsWhenRequestedProviderHasNoConfiguredApiKey() {
        MiniChatGptProperties properties = props();
        properties.getAnthropic().setApiKey("");

        ChatCompletionClientFactory factory = factory(properties);

        assertThatThrownBy(() -> factory.clientFor("anthropic"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void usesResponsesClientForOpenAiReasoningModelInAutoMode() {
        MiniChatGptProperties properties = props();
        properties.getOpenai().setApiKey("sk-openai");
        properties.getOpenai().setChatModel("gpt-6.2-sol-healthcare");
        properties.getOpenai().setReasoningEffort("medium");

        ChatClientFacade facade = factory(properties).clientFor("openai");

        assertThat(facade).isInstanceOf(OpenAiResponsesChatClient.class);
    }

    @Test
    void usesResponsesClientForGpt6AstraInAutoMode() {
        MiniChatGptProperties properties = props();
        properties.getOpenai().setApiKey("sk-openai");
        properties.getOpenai().setChatModel("gpt-6-astra");

        ChatClientFacade facade = factory(properties).clientFor("openai");

        assertThat(facade).isInstanceOf(OpenAiResponsesChatClient.class);
    }

    @Test
    void keepsChatCompletionsForNonReasoningOpenAiModel() {
        MiniChatGptProperties properties = props();
        properties.getOpenai().setApiKey("sk-openai");
        properties.getOpenai().setChatModel("gpt-4o-mini");

        ChatClientFacade facade = factory(properties).clientFor("openai");

        assertThat(facade).isInstanceOf(SpringAiChatClient.class);
    }

    @Test
    void rejectsChatCompletionsForOpenAiReasoningModel() {
        MiniChatGptProperties properties = props();
        properties.getOpenai().setApiKey("sk-openai");
        properties.getOpenai().setChatModel("gpt-6-astra");
        properties.getOpenai().setChatApi("chat-completions");

        assertThatThrownBy(() -> factory(properties).clientFor("openai"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requires chat_api=responses");
    }

    @Test
    void keepsAnthropicOnChatCompletionsRegardlessOfResponsesConfig() {
        MiniChatGptProperties properties = props();
        properties.getAnthropic().setApiKey("sk-ant");
        properties.getAnthropic().setChatModel("claude-sonnet-5-5");

        ChatClientFacade facade = factory(properties).clientFor("anthropic");

        assertThat(facade).isInstanceOf(SpringAiChatClient.class);
    }
}

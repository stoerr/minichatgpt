package net.stoerr.minichatgpt.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.observation.ObservationRegistry;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ChatCompletionClientFactoryTest {

    private final ObservationRegistry observationRegistry = ObservationRegistry.create();

    private MiniChatGptProperties props() {
        return new MiniChatGptProperties();
    }

    @Test
    void buildsOpenAiClientFromMatchingConfKey() {
        MiniChatGptProperties properties = props();
        properties.getOpenai().setApiKey("sk-openai");
        properties.getOpenai().setChatModel("gpt-5.5");

        ChatCompletionClientFactory factory = new ChatCompletionClientFactory(properties, observationRegistry);
        ChatClientFacade facade = factory.clientFor("openai");

        assertThat(facade).isNotNull();
    }

    @Test
    void buildsAnthropicClientFromMatchingConfKey() {
        MiniChatGptProperties properties = props();
        properties.getAnthropic().setApiKey("sk-ant");
        properties.getAnthropic().setChatModel("claude-sonnet-5-5");

        ChatCompletionClientFactory factory = new ChatCompletionClientFactory(properties, observationRegistry);
        ChatClientFacade facade = factory.clientFor("anthropic");

        assertThat(facade).isNotNull();
    }

    @Test
    void returnsNullForAutoOrUnknownProvider() {
        ChatCompletionClientFactory factory = new ChatCompletionClientFactory(props(), observationRegistry);

        assertThat(factory.clientFor("auto")).isNull();
        assertThat(factory.clientFor(null)).isNull();
        assertThat(factory.clientFor("some-other")).isNull();
    }

    @Test
    void throwsWhenRequestedProviderHasNoConfiguredApiKey() {
        MiniChatGptProperties properties = props();
        properties.getAnthropic().setApiKey("");

        ChatCompletionClientFactory factory = new ChatCompletionClientFactory(properties, observationRegistry);

        assertThatThrownBy(() -> factory.clientFor("anthropic"))
                .isInstanceOf(ResponseStatusException.class);
    }
}

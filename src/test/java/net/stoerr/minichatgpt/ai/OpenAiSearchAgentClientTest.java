package net.stoerr.minichatgpt.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import net.stoerr.minichatgpt.service.ModelLoggingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class OpenAiSearchAgentClientTest {

    @Mock
    private OpenAiApi openAiApi;

    @Mock
    private ModelLoggingService modelLoggingService;

    @Test
    void searchBuildsRequestLogsAndReturnsTrimmedFirstChoice() {
        OpenAiSearchAgentClient client = new OpenAiSearchAgentClient(openAiApi, "search-model", modelLoggingService);
        OpenAiApi.ChatCompletion response = new OpenAiApi.ChatCompletion(
                "id-1",
                java.util.List.of(new OpenAiApi.ChatCompletion.Choice(
                        null,
                        0,
                        new OpenAiApi.ChatCompletionMessage("  answer text  ", OpenAiApi.ChatCompletionMessage.Role.ASSISTANT),
                        null
                )),
                1L,
                "search-model",
                null,
                null,
                "chat.completion",
                null
        );
        ArgumentCaptor<OpenAiApi.ChatCompletionRequest> requestCaptor = ArgumentCaptor.forClass(OpenAiApi.ChatCompletionRequest.class);
        when(openAiApi.chatCompletionEntity(requestCaptor.capture())).thenReturn(ResponseEntity.ok(response));

        String result = client.search("  search task ");

        assertThat(result).isEqualTo("answer text");
        assertThat(requestCaptor.getValue().model()).isEqualTo("search-model");
        assertThat(requestCaptor.getValue().messages())
                .extracting(OpenAiApi.ChatCompletionMessage::role)
                .containsExactly(OpenAiApi.ChatCompletionMessage.Role.SYSTEM, OpenAiApi.ChatCompletionMessage.Role.USER);
        assertThat(requestCaptor.getValue().messages().get(1).content()).isEqualTo("search task");
        verify(modelLoggingService).write(contains("-request.json"), contains("\"task\":\"search task\""));
        verify(modelLoggingService).write(contains("-response.json"), any(String.class));
    }

    @Test
    void searchReturnsEmptyStringForBlankTask() {
        OpenAiSearchAgentClient client = new OpenAiSearchAgentClient(openAiApi, "search-model", modelLoggingService);

        assertThat(client.search("   ")).isEmpty();
    }

    @Test
    void searchLogsAndRethrowsErrors() {
        OpenAiSearchAgentClient client = new OpenAiSearchAgentClient(openAiApi, "search-model", modelLoggingService);
        when(openAiApi.chatCompletionEntity(any())).thenThrow(new RuntimeException("boom"));

        assertThatThrownBy(() -> client.search("task"))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("boom");

        verify(modelLoggingService).write(contains("-error.json"), contains("\"message\":\"boom\""));
    }
}

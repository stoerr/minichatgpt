package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import net.stoerr.minichatgpt.dto.AgentMessageDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

class AgentServiceTest {

    private AgentService service;

    @BeforeEach
    void setUp() {
        OpenAiChatModel chatModel = mock(OpenAiChatModel.class);
        when(chatModel.getDefaultOptions()).thenReturn(OpenAiChatOptions.builder().build());
        service = new AgentService(chatModel, null, null, mock(ModelLoggingService.class));
    }

    private String canvasText(Message message) {
        assertThat(message).isInstanceOf(SystemMessage.class);
        return message.getText();
    }

    @Test
    void includesCanvasAsUserMessageWhenPresent() {
        List<Message> messages = service.buildSpringMessages(
                List.of(new AgentMessageDto("user", "hello")),
                "agent role",
                "project prompt",
                "# my canvas\nsome content");

        assertThat(messages).hasSize(4);
        assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(messages.get(1)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(2)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(3)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(2).getText()).contains("# my canvas").contains("some content");
    }

    @Test
    void omitsCanvasWhenBlank() {
        List<Message> messages = service.buildSpringMessages(
                List.of(new AgentMessageDto("user", "hello")),
                "agent role",
                "project prompt",
                "   ");

        assertThat(messages).hasSize(3);
        assertThat(canvasText(messages.get(0))).isEqualTo("agent role");
        assertThat(messages).noneMatch(m -> m.getText() != null && m.getText().contains("Canvas (markdown)"));
    }
}

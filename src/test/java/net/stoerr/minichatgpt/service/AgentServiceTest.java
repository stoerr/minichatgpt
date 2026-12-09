package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import net.stoerr.minichatgpt.dto.AgentMessageDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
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

    @Test
    void sendsProjectAndCanvasAsSystemMessagesAndAgentPromptLast() {
        List<Message> messages = service.buildSpringMessages(
                List.of(new AgentMessageDto("user", "hello"), new AgentMessageDto("assistant", "hi")),
                "agent role",
                "project prompt",
                "# my canvas\nsome content");

        assertThat(messages).hasSize(5);
        assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(messages.get(0).getText()).isEqualTo("project prompt");
        assertThat(messages.get(1)).isInstanceOf(SystemMessage.class);
        assertThat(messages.get(1).getText()).contains("# my canvas").contains("some content");
        assertThat(messages.get(2)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(3)).isInstanceOf(AssistantMessage.class);
        assertThat(messages.get(4)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(4).getText()).isEqualTo("agent role");
    }

    @Test
    void omitsCanvasWhenBlank() {
        List<Message> messages = service.buildSpringMessages(
                List.of(new AgentMessageDto("user", "hello")),
                "agent role",
                "project prompt",
                "   ");

        assertThat(messages).hasSize(3);
        assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(messages.get(0).getText()).isEqualTo("project prompt");
        assertThat(messages).noneMatch(m -> m.getText() != null && m.getText().contains("Canvas (markdown)"));
        assertThat(messages.get(2).getText()).isEqualTo("agent role");
    }
}

package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import net.stoerr.minichatgpt.dto.ChatRequestDto;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

class PromptAssemblyServiceTest {

    private final PromptAssemblyService service = new PromptAssemblyService();

    @Test
    void buildPromptPrependsSystemSpeechToolAndCanvasMessagesBeforeHistory() {
        ProjectEntity project = project("Project system");
        ConversationEntity conversation = conversation("## Canvas");
        MessageEntity user = message("user", "Hello");
        ChatRequestDto request = new ChatRequestDto(
                null,
                null,
                "Hi",
                null,
                null,
                null,
                "Speech system",
                null,
                true,
                true
        );

        List<Message> prompt = service.buildPrompt(
                project,
                conversation,
                List.of(user),
                request,
                List.of("tool_one()", "tool_two()")
        );

        assertThat(prompt).hasSize(5);
        assertThat(prompt.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(prompt.get(0).getText()).isEqualTo("Project system");
        assertThat(prompt.get(1)).isInstanceOf(SystemMessage.class);
        assertThat(prompt.get(1).getText()).isEqualTo("Speech system");
        assertThat(prompt.get(2)).isInstanceOf(SystemMessage.class);
        assertThat(prompt.get(2).getText()).contains("tool_one()");
        assertThat(prompt.get(3)).isInstanceOf(SystemMessage.class);
        assertThat(prompt.get(3).getText()).contains("## Canvas");
        assertThat(prompt.get(4)).isInstanceOf(UserMessage.class);
        assertThat(prompt.get(4).getText()).isEqualTo("Hello");
    }

    @Test
    void buildPromptConvertsUserAssistantAndToolMessages() {
        ProjectEntity project = project("");
        ConversationEntity conversation = conversation("");
        MessageEntity user = message("user", "User text");
        user.setMetadata(new MessageMetadata(List.of(new SearchToolRun("find docs", "found"))));

        MessageEntity assistant = message("assistant", "Assistant text");
        assistant.setMetadata(new MessageMetadata(List.of(new SearchToolRun("search web", "answer"))));
        assistant.setToolCalls(List.of(ToolCallSpec.of("call-1", "search_documentstore", "{\"query\":\"q\"}")));

        MessageEntity tool = message("tool", "{\"status\":\"ok\"}");
        tool.setToolCallId("call-1");
        tool.setToolName("search_documentstore");

        ChatRequestDto request = new ChatRequestDto(
                null,
                null,
                "ignored",
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );

        List<Message> prompt = service.buildPrompt(project, conversation, List.of(user, assistant, tool), request, List.of());

        assertThat(prompt.get(0)).isInstanceOf(UserMessage.class);
        UserMessage userMessage = (UserMessage) prompt.get(0);
        assertThat(userMessage.getText()).isEqualTo("User text");
        assertThat(userMessage.getMetadata()).containsKey("search_tool_runs");

        assertThat(prompt.get(1)).isInstanceOf(AssistantMessage.class);
        AssistantMessage assistantMessage = (AssistantMessage) prompt.get(1);
        assertThat(assistantMessage.getText()).isEqualTo("Assistant text");
        assertThat(assistantMessage.getToolCalls()).singleElement().satisfies(toolCall -> {
            assertThat(toolCall.name()).isEqualTo("search_documentstore");
            assertThat(toolCall.id()).isEqualTo("call-1");
        });
        assertThat(assistantMessage.getMetadata()).containsKey("search_tool_runs");

        assertThat(prompt.get(2)).isInstanceOf(ToolResponseMessage.class);
        ToolResponseMessage toolMessage = (ToolResponseMessage) prompt.get(2);
        assertThat(toolMessage.getResponses()).singleElement().satisfies(response -> {
            assertThat(response.id()).isEqualTo("call-1");
            assertThat(response.name()).isEqualTo("search_documentstore");
            assertThat(response.responseData()).isEqualTo("{\"status\":\"ok\"}");
        });
    }

    private ProjectEntity project(String systemPrompt) {
        ProjectEntity project = new ProjectEntity();
        project.setId("default");
        project.setName("Project");
        project.setSystemPrompt(systemPrompt);
        return project;
    }

    private ConversationEntity conversation(String canvasMarkdown) {
        ConversationEntity conversation = new ConversationEntity();
        conversation.setId("conversation-1");
        conversation.setCanvasMarkdown(canvasMarkdown);
        conversation.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        conversation.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return conversation;
    }

    private MessageEntity message(String role, String content) {
        MessageEntity message = new MessageEntity();
        message.setRole(role);
        message.setContent(content);
        message.setMetadata(MessageMetadata.empty());
        message.setToolCalls(List.of());
        message.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return message;
    }
}

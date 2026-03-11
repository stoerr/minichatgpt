package net.stoerr.minichatgpt.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

        assertEquals(5, prompt.size());
        assertInstanceOf(SystemMessage.class, prompt.get(0));
        assertEquals("Project system", prompt.get(0).getText());
        assertInstanceOf(SystemMessage.class, prompt.get(1));
        assertEquals("Speech system", prompt.get(1).getText());
        assertInstanceOf(SystemMessage.class, prompt.get(2));
        assertTrue(prompt.get(2).getText().contains("tool_one()"));
        assertInstanceOf(SystemMessage.class, prompt.get(3));
        assertTrue(prompt.get(3).getText().contains("## Canvas"));
        assertInstanceOf(UserMessage.class, prompt.get(4));
        assertEquals("Hello", prompt.get(4).getText());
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

        UserMessage userMessage = assertInstanceOf(UserMessage.class, prompt.get(0));
        assertEquals("User text", userMessage.getText());
        assertTrue(userMessage.getMetadata().containsKey("search_tool_runs"));

        AssistantMessage assistantMessage = assertInstanceOf(AssistantMessage.class, prompt.get(1));
        assertEquals("Assistant text", assistantMessage.getText());
        assertEquals(1, assistantMessage.getToolCalls().size());
        assertEquals("search_documentstore", assistantMessage.getToolCalls().get(0).name());
        assertTrue(assistantMessage.getMetadata().containsKey("search_tool_runs"));

        ToolResponseMessage toolMessage = assertInstanceOf(ToolResponseMessage.class, prompt.get(2));
        assertEquals(1, toolMessage.getResponses().size());
        assertEquals("call-1", toolMessage.getResponses().get(0).id());
        assertEquals("search_documentstore", toolMessage.getResponses().get(0).name());
        assertEquals("{\"status\":\"ok\"}", toolMessage.getResponses().get(0).responseData());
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

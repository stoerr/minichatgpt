package net.stoerr.minichatgpt.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.ConversationRepository;
import net.stoerr.minichatgpt.repository.MessageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class ConversationServiceTest {

    @Mock
    private ConversationRepository conversationRepository;

    @Mock
    private MessageRepository messageRepository;

    @Mock
    private ProjectService projectService;

    private ConversationService conversationService;

    @BeforeEach
    void setUp() {
        conversationService = new ConversationService(conversationRepository, messageRepository, projectService);
    }

    @Test
    void activePathFollowsRootAndActiveChildLinks() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        MessageEntity user = message(1L, conversation, null, 2L, "user", "Question");
        MessageEntity assistant = message(2L, conversation, 1L, 3L, "assistant", "Answer");
        MessageEntity selectedBranch = message(3L, conversation, 2L, null, "user", "Follow-up");
        MessageEntity ignoredBranch = message(4L, conversation, 2L, null, "user", "Other follow-up");
        when(messageRepository.findByConversation_IdOrderByIdAsc(conversation.getId()))
                .thenReturn(List.of(user, assistant, selectedBranch, ignoredBranch));

        List<Long> pathIds = conversationService.activePath(conversation).stream().map(MessageEntity::getId).toList();

        assertEquals(List.of(1L, 2L, 3L), pathIds);
    }

    @Test
    void branchInfoNumbersSiblingUserMessages() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        MessageEntity root = message(1L, conversation, null, 2L, "assistant", "Root");
        MessageEntity first = message(10L, conversation, 1L, null, "user", "First");
        MessageEntity second = message(11L, conversation, 1L, null, "user", "Second");
        MessageEntity third = message(12L, conversation, 1L, null, "user", "Third");
        when(messageRepository.findByConversation_IdOrderByIdAsc(conversation.getId()))
                .thenReturn(List.of(root, first, second, third));

        Map<Long, ConversationService.BranchInfo> branchInfo = conversationService.branchInfo(conversation.getId());

        assertEquals(1, branchInfo.get(10L).branchIndex());
        assertEquals(3, branchInfo.get(10L).branchCount());
        assertEquals(11L, branchInfo.get(10L).branchNextId());
        assertEquals(10L, branchInfo.get(11L).branchPrevId());
        assertEquals(12L, branchInfo.get(11L).branchNextId());
        assertEquals(11L, branchInfo.get(12L).branchPrevId());
    }

    @Test
    void findEditableMessageRejectsAssistantMessages() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        MessageEntity user = message(1L, conversation, null, 2L, "user", "Question");
        MessageEntity assistant = message(2L, conversation, 1L, null, "assistant", "Answer");
        when(conversationRepository.findWithProjectById(conversation.getId())).thenReturn(Optional.of(conversation));
        when(messageRepository.findByConversation_IdOrderByIdAsc(conversation.getId())).thenReturn(List.of(user, assistant));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> conversationService.findEditableMessage(conversation.getId(), 1, null)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("Only user messages can be edited", exception.getReason());
    }

    @Test
    void selectUserMessageActivatesSiblingBranchOnParent() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        MessageEntity parent = message(2L, conversation, 1L, 4L, "assistant", "Answer");
        MessageEntity branch = message(5L, conversation, 2L, null, "user", "Selected branch");
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(messageRepository.save(any(MessageEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(conversationRepository.findWithProjectById(conversation.getId())).thenReturn(Optional.of(conversation));
        when(messageRepository.findById(5L)).thenReturn(Optional.of(branch));
        when(messageRepository.findById(2L)).thenReturn(Optional.of(parent));

        conversationService.selectUserMessage(conversation.getId(), 5L);

        assertEquals(5L, parent.getActiveChildId());
        verify(messageRepository).save(parent);
        verify(conversationRepository).save(conversation);
    }

    @Test
    void interruptLastAssistantDeletesShortReplyAndClearsParentPointer() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        MessageEntity user = message(1L, conversation, null, 2L, "user", "Question");
        MessageEntity assistant = message(2L, conversation, 1L, null, "assistant", "Long answer");
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(messageRepository.save(any(MessageEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(conversationRepository.findWithProjectById(conversation.getId())).thenReturn(Optional.of(conversation));
        when(messageRepository.findByConversation_IdOrderByIdAsc(conversation.getId())).thenReturn(List.of(user, assistant));
        when(messageRepository.findById(1L)).thenReturn(Optional.of(user));

        conversationService.interruptLastAssistant(conversation.getId(), "too short");

        assertNull(user.getActiveChildId());
        verify(messageRepository).delete(assistant);
        verify(messageRepository).save(user);
        verify(conversationRepository).save(conversation);
    }

    private ConversationEntity conversation(String id, Long rootMessageId) {
        ConversationEntity conversation = new ConversationEntity();
        conversation.setId(id);
        conversation.setProject(project("default"));
        conversation.setTitle("Conversation");
        conversation.setRootMessageId(rootMessageId);
        conversation.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        conversation.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return conversation;
    }

    private ProjectEntity project(String id) {
        ProjectEntity project = new ProjectEntity();
        project.setId(id);
        project.setName("Project");
        return project;
    }

    private MessageEntity message(
            Long id,
            ConversationEntity conversation,
            Long parentId,
            Long activeChildId,
            String role,
            String content
    ) {
        MessageEntity message = new MessageEntity();
        message.setId(id);
        message.setConversation(conversation);
        message.setParentId(parentId);
        message.setActiveChildId(activeChildId);
        message.setRole(role);
        message.setContent(content);
        message.setMetadata(MessageMetadata.empty());
        message.setToolCalls(List.of());
        message.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return message;
    }
}

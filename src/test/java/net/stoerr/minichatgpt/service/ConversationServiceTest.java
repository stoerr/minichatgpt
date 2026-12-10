package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.model.CanvasVersionEntity;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.CanvasVersionRepository;
import net.stoerr.minichatgpt.repository.ConversationRepository;
import net.stoerr.minichatgpt.repository.MessageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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

    @Mock
    private CanvasVersionRepository canvasVersionRepository;

    private Clock clock;

    private ConversationService conversationService;

    @BeforeEach
    void setUp() {
        clock = Clock.systemUTC();
        conversationService = new ConversationService(conversationRepository, messageRepository, projectService, canvasVersionRepository, clock, new MiniChatGptProperties());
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

        assertThat(pathIds).containsExactly(1L, 2L, 3L);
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

        assertThat(branchInfo.get(10L))
                .returns(1, ConversationService.BranchInfo::branchIndex)
                .returns(3, ConversationService.BranchInfo::branchCount)
                .returns(11L, ConversationService.BranchInfo::branchNextId);
        assertThat(branchInfo.get(11L))
                .returns(10L, ConversationService.BranchInfo::branchPrevId)
                .returns(12L, ConversationService.BranchInfo::branchNextId);
        assertThat(branchInfo.get(12L))
                .returns(11L, ConversationService.BranchInfo::branchPrevId);
    }

    @Test
    void findEditableMessageAllowsAssistantMessages() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        MessageEntity user = message(1L, conversation, null, 2L, "user", "Question");
        MessageEntity assistant = message(2L, conversation, 1L, null, "assistant", "Answer");
        when(conversationRepository.findWithProjectById(conversation.getId())).thenReturn(Optional.of(conversation));
        when(messageRepository.findByConversation_IdOrderByIdAsc(conversation.getId())).thenReturn(List.of(user, assistant));

        MessageEntity editable = conversationService.findEditableMessage(conversation.getId(), 1, null);
        assertThat(editable.getId()).isEqualTo(2L);
    }

    @Test
    void findEditableMessageRejectsOtherRoles() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        MessageEntity user = message(1L, conversation, null, 2L, "user", "Question");
        MessageEntity assistant = message(2L, conversation, 1L, 3L, "assistant", "Answer");
        MessageEntity tool = message(3L, conversation, 2L, null, "tool", "Tool result");
        when(conversationRepository.findWithProjectById(conversation.getId())).thenReturn(Optional.of(conversation));
        when(messageRepository.findByConversation_IdOrderByIdAsc(conversation.getId())).thenReturn(List.of(user, assistant, tool));

        assertThatThrownBy(() -> conversationService.findEditableMessage(conversation.getId(), 2, null))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(exception.getReason()).isEqualTo("Only user or assistant messages can be edited");
                });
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

        assertThat(parent.getActiveChildId()).isEqualTo(5L);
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

        assertThat(user.getActiveChildId()).isNull();
        verify(messageRepository).delete(assistant);
        verify(messageRepository).save(user);
        verify(conversationRepository).save(conversation);
    }

    @Test
    void applyMemorySettingsTurnsSwitchesOffWhenScopeIsNone() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        conversationService.applyMemorySettings(conversation, MemoryScope.NONE, true, true);

        assertThat(conversation.getMemoryScope()).isEqualTo(MemoryScope.NONE);
        assertThat(conversation.isAutomaticMemoryRead()).isFalse();
        assertThat(conversation.isMemoryWriteEnabled()).isFalse();
    }

    @Test
    void setFavoriteUpdatesConversationFlagWithoutTouchingTimestamp() {
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById(conversation.getId())).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ConversationEntity updated = conversationService.setFavorite(conversation.getId(), true);

        assertThat(updated.isFavorite()).isTrue();
        verify(conversationRepository).save(conversation);
    }

    @Test
    void nextCopyTitleIncrementsExistingCopySuffix() {
        String[][] cases = {
            {"My Chat", "My Chat (Copy)"},
            {"My Chat (Copy)", "My Chat (Copy 2)"},
            {"My Chat (Copy 2)", "My Chat (Copy 3)"},
            {"(Copy)", "(Copy 2)"},
            {"(Copy 10)", "(Copy 11)"},
            {"My Chat (Copy) 3", "My Chat (Copy) 3 (Copy)"},
        };
        for (String[] testCase : cases) {
            assertThat(ConversationService.nextCopyTitle(testCase[0], List.of(testCase[0]))).isEqualTo(testCase[1]);
        }
        assertThat(ConversationService.nextCopyTitle(null, List.of())).isNull();
    }

    @Test
    void nextCopyTitleSkipsTitlesAlreadyTakenInProject() {
        // Original still present plus a " (Copy)" already from a previous copy -> pick " (Copy 2)".
        assertThat(ConversationService.nextCopyTitle(
                "My Chat", List.of("My Chat", "My Chat (Copy)"))).isEqualTo("My Chat (Copy 2)");
        // Fills the first free slot.
        assertThat(ConversationService.nextCopyTitle(
                "My Chat", List.of("My Chat", "My Chat (Copy)", "My Chat (Copy 3)")))
                .isEqualTo("My Chat (Copy 2)");
        // Re-copying the " (Copy 2)" copy skips gaps: 2 and 4 exist, so 3 is the next free slot.
        assertThat(ConversationService.nextCopyTitle(
                "My Chat (Copy 2)", List.of("My Chat", "My Chat (Copy 2)", "My Chat (Copy 4)")))
                .isEqualTo("My Chat (Copy 3)");
        // Distinct bases never interfere.
        assertThat(ConversationService.nextCopyTitle(
                "My Chat", List.of("My Chat", "Other Chat (Copy)"))).isEqualTo("My Chat (Copy)");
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

    private ConversationService serviceWith(Clock testClock) {
        return new ConversationService(conversationRepository, messageRepository, projectService, canvasVersionRepository, testClock, new MiniChatGptProperties());
    }

    private CanvasVersionEntity canvasVersion(int version, Instant createdAt) {
        CanvasVersionEntity entity = new CanvasVersionEntity();
        entity.setId((long) version);
        entity.setVersion(version);
        entity.setCanvasMarkdown("v" + version);
        entity.setUpdatedBy("user");
        entity.setCreatedAt(createdAt);
        return entity;
    }

    @Test
    void canvasVersionRecordedForFirstSave() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(canvasVersionRepository.findTopByConversationIdOrderByVersionDesc("conversation-1")).thenReturn(Optional.empty());
        when(canvasVersionRepository.save(any(CanvasVersionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        conversationService.updateCanvas("conversation-1", "# draft", "user");

        ArgumentCaptor<CanvasVersionEntity> captor = ArgumentCaptor.forClass(CanvasVersionEntity.class);
        verify(canvasVersionRepository).save(captor.capture());
        assertThat(captor.getValue().getVersion()).isEqualTo(1);
        assertThat(captor.getValue().getCanvasMarkdown()).isEqualTo("# draft");
        assertThat(captor.getValue().getCreatedAt()).isEqualTo(t);
    }

    @Test
    void userEditsWithinGapOverwritePreviousVersionInsteadOfCreatingNewOne() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        CanvasVersionEntity previous = canvasVersion(1, t);
        when(canvasVersionRepository.findTopByConversationIdOrderByVersionDesc("conversation-1"))
                .thenReturn(Optional.of(previous));
        when(canvasVersionRepository.save(any(CanvasVersionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        conversation.setCanvasMarkdown("first draft");
        conversation.setCanvasUpdatedAt(t);
        // Same instant -> within the gap, so this user edit must overwrite the existing version,
        // not create a new one.
        conversationService.updateCanvas("conversation-1", "first draft, then more typing", "user");

        ArgumentCaptor<CanvasVersionEntity> captor = ArgumentCaptor.forClass(CanvasVersionEntity.class);
        verify(canvasVersionRepository).save(captor.capture());
        assertThat(captor.getValue().getVersion()).isEqualTo(1);
        assertThat(captor.getValue().getCanvasMarkdown()).isEqualTo("first draft, then more typing");
        assertThat(captor.getValue().getCreatedAt()).isEqualTo(t);
    }

    @Test
    void userEditsAfterGapCreateNewVersion() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(canvasVersionRepository.findTopByConversationIdOrderByVersionDesc("conversation-1"))
                .thenReturn(Optional.of(canvasVersion(1, t)));
        when(canvasVersionRepository.save(any(CanvasVersionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        conversationService = serviceWith(Clock.fixed(t.plus(java.time.Duration.ofMinutes(6)), java.time.ZoneOffset.UTC));
        conversation.setCanvasMarkdown("first draft");
        conversationService.updateCanvas("conversation-1", "first draft, edited later", "user");

        ArgumentCaptor<CanvasVersionEntity> captor = ArgumentCaptor.forClass(CanvasVersionEntity.class);
        verify(canvasVersionRepository).save(captor.capture());
        assertThat(captor.getValue().getVersion()).isEqualTo(2);
        assertThat(captor.getValue().getUpdatedBy()).isEqualTo("user");
    }
    @Test
    void staleBaseCanvasUpdatedAtThrowsConflict() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        // Server canvas is newer than the client's base (another session saved at t).
        conversation.setCanvasMarkdown("server draft");
        conversation.setCanvasUpdatedAt(t);

        // Client's base is older → conflict, nothing saved.
        assertThatThrownBy(() ->
                conversationService.updateCanvas("conversation-1", "client draft", "user", t.minusSeconds(5)))
                .isInstanceOf(CanvasConflictException.class)
                .extracting(e -> ((CanvasConflictException) e).getCurrent().getCanvasMarkdown())
                .isEqualTo("server draft");
        verify(conversationRepository, org.mockito.Mockito.never()).save(any(ConversationEntity.class));
    }

    @Test
    void matchingBaseCanvasUpdatedAtSaves() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(canvasVersionRepository.findTopByConversationIdOrderByVersionDesc("conversation-1")).thenReturn(Optional.empty());
        when(canvasVersionRepository.save(any(CanvasVersionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        conversation.setCanvasMarkdown("first");
        conversation.setCanvasUpdatedAt(t.minusSeconds(5));

        // Client's base matches the server's stored timestamp → save succeeds.
        ConversationEntity saved = conversationService.updateCanvas("conversation-1", "new draft", "user", t.minusSeconds(5));
        assertThat(saved.getCanvasMarkdown()).isEqualTo("new draft");
        assertThat(saved.getCanvasUpdatedAt()).isEqualTo(t);
    }

    @Test
    void nullBaseSkipsConflictCheck() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(canvasVersionRepository.findTopByConversationIdOrderByVersionDesc("conversation-1")).thenReturn(Optional.empty());
        when(canvasVersionRepository.save(any(CanvasVersionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        conversation.setCanvasMarkdown("server draft");
        conversation.setCanvasUpdatedAt(t);

        // AI path (and other non-user callers) pass a null base → no conflict check.
        ConversationEntity saved = conversationService.updateCanvas("conversation-1", "ai draft", "assistant", null);
        assertThat(saved.getCanvasMarkdown()).isEqualTo("ai draft");
    }

    @Test
    void aiEditAlwaysCreatesNewVersionEvenWithinGap() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(canvasVersionRepository.findTopByConversationIdOrderByVersionDesc("conversation-1"))
                .thenReturn(Optional.of(canvasVersion(1, t)));
        when(canvasVersionRepository.save(any(CanvasVersionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        conversation.setCanvasMarkdown("first draft");
        conversationService.updateCanvas("conversation-1", "first draft rewritten by AI", "assistant");

        ArgumentCaptor<CanvasVersionEntity> captor = ArgumentCaptor.forClass(CanvasVersionEntity.class);
        verify(canvasVersionRepository).save(captor.capture());
        assertThat(captor.getValue().getVersion()).isEqualTo(2);
        assertThat(captor.getValue().getUpdatedBy()).isEqualTo("assistant");
    }

    @Test
    void unchangedCanvasDoesNotRecordVersion() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        conversation.setCanvasUpdatedAt(t.plusSeconds(21));
        conversationService.updateCanvas("conversation-1", conversation.getCanvasMarkdown(), "user");

        verify(canvasVersionRepository, org.mockito.Mockito.never()).findTopByConversationIdOrderByVersionDesc(any());
        verify(canvasVersionRepository, org.mockito.Mockito.never()).save(any(CanvasVersionEntity.class));
    }

    @Test
    void restoreCanvasVersionImplicitlySavesCurrentStateFirst() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        conversation.setCanvasMarkdown("unsaved work");
        conversation.setCanvasUpdatedBy("user");
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(canvasVersionRepository.findByConversationIdAndVersion("conversation-1", 2))
                .thenReturn(Optional.of(canvasVersion(2, t)));
        when(canvasVersionRepository.findTopByConversationIdOrderByVersionDesc("conversation-1"))
                .thenReturn(Optional.of(canvasVersion(1, t)));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        conversationService.restoreCanvasVersion("conversation-1", 2);

        // The current working state is implicitly saved as a new version before the
        // restore overwrites it, and the restore itself creates another fresh version.
        ArgumentCaptor<CanvasVersionEntity> captor = ArgumentCaptor.forClass(CanvasVersionEntity.class);
        verify(canvasVersionRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues().get(0).getCanvasMarkdown()).isEqualTo("unsaved work");
        assertThat(captor.getAllValues().get(0).getVersion()).isEqualTo(2);
        // The restore target becomes the current canvas.
        assertThat(conversation.getCanvasMarkdown()).isEqualTo("v2");
    }

    @Test
    void restoreCanvasVersionSkipsImplicitSaveWhenCurrentStateMatchesTarget() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        ConversationEntity conversation = conversation("conversation-1", 1L);
        conversation.setCanvasMarkdown("v2");
        when(conversationRepository.findWithProjectById("conversation-1")).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(ConversationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(canvasVersionRepository.findByConversationIdAndVersion("conversation-1", 2))
                .thenReturn(Optional.of(canvasVersion(2, t)));

        conversationService = serviceWith(Clock.fixed(t, java.time.ZoneOffset.UTC));
        // Canvas already equals the restore target -> nothing to implicitly save.
        conversationService.restoreCanvasVersion("conversation-1", 2);

        verify(canvasVersionRepository, org.mockito.Mockito.never()).save(any(CanvasVersionEntity.class));
        assertThat(conversation.getCanvasMarkdown()).isEqualTo("v2");
    }

    @Test
    void purgeKeepsEverythingWhileChatHasMinEntriesOrFewer() {
        when(canvasVersionRepository.countByConversationId("conversation-1")).thenReturn(50L);
        Instant now = Instant.parse("2026-12-10T00:00:00Z");

        int purged = serviceWith(Clock.fixed(now, java.time.ZoneOffset.UTC), 50, 30).purgeExpiredCanvasVersions("conversation-1");

        assertThat(purged).isZero();
        verify(canvasVersionRepository, org.mockito.Mockito.never()).deleteAll(any());
    }

    @Test
    void purgeDeletesOnlyExpiredEntriesAndKeepsNewest() {
        Instant now = Instant.parse("2026-12-10T00:00:00Z");
        when(canvasVersionRepository.countByConversationId("conversation-1")).thenReturn(5L);
        when(canvasVersionRepository.findByConversationIdOrderByVersionDesc("conversation-1")).thenReturn(List.of(
                canvasVersion(5, now.minus(java.time.Duration.ofDays(1))),
                canvasVersion(4, now.minus(java.time.Duration.ofDays(40))),
                canvasVersion(3, now.minus(java.time.Duration.ofDays(31))),
                canvasVersion(2, now.minus(java.time.Duration.ofDays(29))),
                canvasVersion(1, now.minus(java.time.Duration.ofDays(60)))));

        int purged = serviceWith(Clock.fixed(now, java.time.ZoneOffset.UTC), 2, 30).purgeExpiredCanvasVersions("conversation-1");

        assertThat(purged).isEqualTo(3);
        ArgumentCaptor<List<CanvasVersionEntity>> deleted = ArgumentCaptor.forClass(List.class);
        verify(canvasVersionRepository).deleteAll(deleted.capture());
        assertThat(deleted.getValue()).extracting(CanvasVersionEntity::getVersion).containsExactly(4, 3, 1);
    }

    @Test
    void purgeNeverDeletesNewestEntryEvenWhenExpired() {
        Instant now = Instant.parse("2026-12-10T00:00:00Z");
        when(canvasVersionRepository.countByConversationId("conversation-1")).thenReturn(3L);
        when(canvasVersionRepository.findByConversationIdOrderByVersionDesc("conversation-1")).thenReturn(List.of(
                canvasVersion(3, now.minus(java.time.Duration.ofDays(90))),
                canvasVersion(2, now.minus(java.time.Duration.ofDays(91))),
                canvasVersion(1, now.minus(java.time.Duration.ofDays(92)))));

        int purged = serviceWith(Clock.fixed(now, java.time.ZoneOffset.UTC), 2, 30).purgeExpiredCanvasVersions("conversation-1");

        assertThat(purged).isEqualTo(2);
        ArgumentCaptor<List<CanvasVersionEntity>> deleted = ArgumentCaptor.forClass(List.class);
        verify(canvasVersionRepository).deleteAll(deleted.capture());
        assertThat(deleted.getValue()).extracting(CanvasVersionEntity::getVersion).containsExactly(2, 1);
    }

    private ConversationService serviceWith(Clock testClock, int purgeMinEntries, int purgeAfterDays) {
        MiniChatGptProperties properties = new MiniChatGptProperties();
        properties.getCanvasHistory().setPurgeMinEntries(purgeMinEntries);
        properties.getCanvasHistory().setPurgeAfterDays(purgeAfterDays);
        return new ConversationService(conversationRepository, messageRepository, projectService, canvasVersionRepository, testClock, properties);
    }
}

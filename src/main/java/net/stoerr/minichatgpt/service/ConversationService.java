package net.stoerr.minichatgpt.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import com.fasterxml.jackson.databind.JsonNode;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.model.CanvasVersionEntity;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.CanvasVersionRepository;
import net.stoerr.minichatgpt.repository.ConversationRepository;
import net.stoerr.minichatgpt.repository.MessageRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Manages conversations, message trees, and branching behavior.
 */
@Service
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final ProjectService projectService;
    private final CanvasVersionRepository canvasVersionRepository;
    private final Clock clock;
    private final MiniChatGptProperties properties;

    /**
     * A user (non-AI) canvas edit only becomes a version point once this much time has passed since
     * the last recorded version, collapsing the 600&nbsp;ms autosave bursts into a single point.
     */
    /**
     * While autosaving, the newest canvas version is overwritten in place until this much time
     * has passed since the last freshly recorded version; only then is a new history point created.
     */
    private static final Duration CANVAS_VERSION_GAP = Duration.ofMinutes(5);

    public ConversationService(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository,
            ProjectService projectService,
            CanvasVersionRepository canvasVersionRepository,
            Clock clock,
            MiniChatGptProperties properties
    ) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.projectService = projectService;
        this.canvasVersionRepository = canvasVersionRepository;
        this.clock = clock;
        this.properties = properties;
    }

    /**
     * Purges canvas history entries older than the configured retention, but only while the chat has more
     * than the configured number of entries. The newest entry is always kept. Returns the number deleted.
     */
    @Transactional
    public int purgeExpiredCanvasVersions(String conversationId) {
        MiniChatGptProperties.CanvasHistory settings = properties.getCanvasHistory();
        if (canvasVersionRepository.countByConversationId(conversationId) <= settings.getPurgeMinEntries()) {
            return 0;
        }
        Instant cutoff = Instant.now(clock).minus(Duration.ofDays(settings.getPurgeAfterDays()));
        List<CanvasVersionEntity> expired = canvasVersionRepository
                .findByConversationIdOrderByVersionDesc(conversationId).stream()
                .skip(1)
                .filter(version -> version.getCreatedAt().isBefore(cutoff))
                .toList();
        canvasVersionRepository.deleteAll(expired);
        return expired.size();
    }

    @Transactional(readOnly = true)
    public List<ConversationEntity> listConversations(String projectId) {
        if (projectId == null || projectId.isBlank()) {
            return conversationRepository.findAllByOrderByFavoriteDescUpdatedAtDesc();
        }
        return conversationRepository.findByProject_IdOrderByFavoriteDescUpdatedAtDesc(projectId);
    }

    @Transactional(readOnly = true)
    public ConversationEntity getConversationOrThrow(String conversationId) {
        return conversationRepository.findWithProjectById(conversationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conversation not found"));
    }

    @Transactional(readOnly = true)
    public ConversationView getConversationViewOrThrow(String conversationId) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        return new ConversationView(conversation, activePath(conversation));
    }

    @Transactional
    public ConversationEntity createConversation(String projectId, String title) {
        ProjectEntity project = projectService.getProjectOrThrow(projectId);
        Instant now = Support.now();
        ConversationEntity entity = new ConversationEntity();
        entity.setId(Support.uuid());
        entity.setTitle(title);
        entity.setProject(project);
        entity.setSearchAgentEnabled(false);
        entity.setFavorite(false);
        entity.setMemoryScope(MemoryScope.NONE);
        entity.setAutomaticMemoryRead(false);
        entity.setMemoryWriteEnabled(false);
        entity.setCanvasMarkdown("");
        entity.setLinkedDocumentId(null);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return conversationRepository.save(entity);
    }

    @Transactional
    public ConversationEntity renameConversation(String conversationId, String title) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        conversation.setTitle(title);
        conversation.setUpdatedAt(Support.now());
        return conversationRepository.save(conversation);
    }

    @Transactional
    public ConversationEntity moveConversation(String conversationId, String projectId) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        ProjectEntity targetProject = projectService.getProjectOrThrow(projectId);
        if (!conversation.getProject().getId().equals(targetProject.getId())) {
            conversation.setLinkedDocumentId(null);
        }
        conversation.setProject(targetProject);
        conversation.setUpdatedAt(Support.now());
        return conversationRepository.save(conversation);
    }

    @Transactional
    public ConversationEntity duplicateConversation(String conversationId) {
        ConversationEntity source = getConversationOrThrow(conversationId);
        Instant now = Support.now();
        List<String> existingTitles = conversationRepository
                .findByProject_IdOrderByFavoriteDescUpdatedAtDesc(source.getProject().getId())
                .stream().map(ConversationEntity::getTitle).toList();
        ConversationEntity duplicate = new ConversationEntity();
        duplicate.setId(Support.uuid());
        duplicate.setTitle(nextCopyTitle(source.getTitle(), existingTitles));
        duplicate.setProject(source.getProject());
        duplicate.setSearchAgentEnabled(source.isSearchAgentEnabled());
        duplicate.setFavorite(false);
        duplicate.setMemoryScope(source.getMemoryScope());
        duplicate.setAutomaticMemoryRead(source.isAutomaticMemoryRead());
        duplicate.setMemoryWriteEnabled(source.isMemoryWriteEnabled());
        duplicate.setProvider(source.getProvider());
        duplicate.setCanvasMarkdown(source.getCanvasMarkdown());
        duplicate.setCanvasUpdatedAt(source.getCanvasUpdatedAt());
        duplicate.setCanvasUpdatedBy(source.getCanvasUpdatedBy());
        duplicate.setLinkedDocumentId(null);
        duplicate.setCreatedAt(now);
        duplicate.setUpdatedAt(now);
        ConversationEntity savedConversation = conversationRepository.save(duplicate);

        List<MessageEntity> sourceMessages = messageRepository.findByConversation_IdOrderByIdAsc(conversationId);
        Map<Long, Long> idMap = new HashMap<>();
        List<MessageEntity> duplicatedMessages = new ArrayList<>();
        for (MessageEntity sourceMessage : sourceMessages) {
            MessageEntity duplicateMessage = new MessageEntity();
            duplicateMessage.setConversation(savedConversation);
            duplicateMessage.setRole(sourceMessage.getRole());
            duplicateMessage.setContent(sourceMessage.getContent());
            duplicateMessage.setMetadata(sourceMessage.getMetadata());
            duplicateMessage.setReasoningItems(sourceMessage.getReasoningItems());
            duplicateMessage.setToolCalls(sourceMessage.getToolCalls());
            duplicateMessage.setToolCallId(sourceMessage.getToolCallId());
            duplicateMessage.setToolName(sourceMessage.getToolName());
            duplicateMessage.setCreatedAt(sourceMessage.getCreatedAt());
            if (sourceMessage.getParentId() != null) {
                duplicateMessage.setParentId(idMap.get(sourceMessage.getParentId()));
            }
            MessageEntity savedMessage = messageRepository.save(duplicateMessage);
            idMap.put(sourceMessage.getId(), savedMessage.getId());
            duplicatedMessages.add(savedMessage);
        }

        for (int index = 0; index < sourceMessages.size(); index += 1) {
            MessageEntity sourceMessage = sourceMessages.get(index);
            MessageEntity duplicatedMessage = duplicatedMessages.get(index);
            if (sourceMessage.getActiveChildId() != null) {
                duplicatedMessage.setActiveChildId(idMap.get(sourceMessage.getActiveChildId()));
                messageRepository.save(duplicatedMessage);
            }
        }

        if (source.getRootMessageId() != null) {
            savedConversation.setRootMessageId(idMap.get(source.getRootMessageId()));
        }
        return conversationRepository.save(savedConversation);
    }

    /**
     * Computes the title for a duplicated conversation: a plain title gets a " (Copy)" suffix,
     * then the next free " (Copy N)" is chosen among the existing titles in the same project so
     * that copies never collide, e.g. "My Chat" -> "My Chat (Copy)", and a repeated copy of the
     * same original picks "My Chat (Copy 2)" even if " (Copy)" already exists.
     */
    static String nextCopyTitle(String title, Collection<String> existingTitles) {
        if (title == null) {
            return null;
        }
        String base = stripCopySuffix(title);
        Set<String> existing = existingTitles == null ? Set.of()
                : existingTitles.stream().map(String::strip).collect(Collectors.toSet());
        int copyNumber = copyNumber(title);
        while (existing.contains(candidateTitle(base, copyNumber))) {
            copyNumber += 1;
        }
        return candidateTitle(base, copyNumber);
    }

    /** Strips a trailing " (Copy)" or " (Copy N)" suffix, leaving the base title. */
    private static String stripCopySuffix(String title) {
        Matcher matcher = COPY_TITLE_SUFFIX.matcher(title);
        return matcher.matches() ? matcher.group(1).strip() : title;
    }

    /** The copy number of an already-suffixed title (1 for " (Copy)"), 1 for a plain title. */
    private static int copyNumber(String title) {
        Matcher matcher = COPY_TITLE_SUFFIX.matcher(title);
        if (!matcher.matches()) {
            return 1;
        }
        String number = matcher.group(2);
        return number == null ? 1 : Integer.parseInt(number);
    }

    /** Builds the " (Copy)" / " (Copy N)" title for the given base and number. */
    private static String candidateTitle(String base, int copyNumber) {
        String suffix = copyNumber == 1 ? " (Copy)" : " (Copy " + copyNumber + ")";
        return (base + suffix).stripLeading();
    }

    /**
     * Matches a trailing " (Copy)" or " (Copy N)" suffix; group 1 is the base title,
     * group 2 the existing copy number (null for a plain " (Copy)").
     */
    private static final Pattern COPY_TITLE_SUFFIX = Pattern.compile("^(.*)\\s*\\(Copy(?:\\s+(\\d+))?\\)$");

    @Transactional
    public void deleteConversation(String conversationId) {
        conversationRepository.delete(getConversationOrThrow(conversationId));
    }

    @Transactional
    public ConversationEntity updateCanvas(String conversationId, String markdown, String updatedBy) {
        return updateCanvas(conversationId, markdown, updatedBy, null);
    }

    /**
     * Writes a canvas state. When {@code baseCanvasUpdatedAt} is non-null and the conversation's
     * current {@code canvas_updated_at} is newer (another session saved in the meantime), the write is
     * rejected with a {@link CanvasConflictException} carrying the current state, instead of
     * silently overwriting the other session's work (last-write-wins). AI/internal callers pass null
     * to keep overwrite semantics.
     */
    @Transactional
    public ConversationEntity updateCanvas(String conversationId, String markdown, String updatedBy, Instant baseCanvasUpdatedAt) {
        return updateCanvas(conversationId, markdown, updatedBy, baseCanvasUpdatedAt, false);
    }

    /**
     * Like {@link #updateCanvas(String, String, String, Instant)} but always records the written state
     * as a fresh history point (no autosave collapse), used by restore so the restored content is kept
     * as a distinct version rather than overwriting the just-implicitly-saved state.
     */
    @Transactional
    public ConversationEntity updateCanvasForceNewVersion(String conversationId, String markdown, String updatedBy) {
        return updateCanvas(conversationId, markdown, updatedBy, null, true);
    }

    private ConversationEntity updateCanvas(String conversationId, String markdown, String updatedBy,
            Instant baseCanvasUpdatedAt, boolean forceNewVersion) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        if (baseCanvasUpdatedAt != null && conversation.getCanvasUpdatedAt() != null
                && conversation.getCanvasUpdatedAt().isAfter(baseCanvasUpdatedAt)) {
            throw new CanvasConflictException(conversation);
        }
        // Truncate to microseconds: H2 TIMESTAMP WITH TIME ZONE stores only 6 fractional digits
        // (it rounds to the nearest microsecond). If we keep Java Instant's nanosecond precision in
        // memory but the value read back from H2 after a save is rounded, a later conflict check
        // (stored.isAfter(base)) can see the same write as "newer" than the base the client returned,
        // producing a false 409 — every autosave then conflicts. Truncating here makes the value we
        // hand back to the client (via the PUT response) identical to what H2 stores.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String newMarkdown = markdown == null ? "" : markdown;
        boolean changed = !Objects.equals(conversation.getCanvasMarkdown(), newMarkdown);
        conversation.setCanvasMarkdown(newMarkdown);
        conversation.setCanvasUpdatedAt(now);
        conversation.setCanvasUpdatedBy(updatedBy);
        conversation.setUpdatedAt(now);
        ConversationEntity saved = conversationRepository.save(conversation);
        if (changed) {
            if (forceNewVersion) {
                recordCanvasVersion(conversationId, newMarkdown, updatedBy, now);
            } else {
                recordCanvasVersionIfConscious(conversationId, newMarkdown, updatedBy, now);
            }
        }
        return saved;
    }

    @Transactional
    public ConversationEntity updateCanvasAndLinkedDocument(String conversationId, String markdown, String updatedBy, String linkedDocumentId) {
        ConversationEntity conversation = updateCanvas(conversationId, markdown, updatedBy);
        conversation.setLinkedDocumentId(linkedDocumentId);
        return conversationRepository.save(conversation);
    }

    @Transactional
    public ConversationEntity setLinkedDocument(String conversationId, String linkedDocumentId) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        conversation.setLinkedDocumentId(linkedDocumentId == null || linkedDocumentId.isBlank() ? null : linkedDocumentId);
        conversation.setUpdatedAt(Support.now());
        return conversationRepository.save(conversation);
    }

    @Transactional
    public void clearLinkedDocumentReferences(String documentId) {
        if (documentId == null || documentId.isBlank()) {
            return;
        }
        Instant now = Support.now();
        for (ConversationEntity conversation : conversationRepository.findByLinkedDocumentId(documentId)) {
            conversation.setLinkedDocumentId(null);
            conversation.setUpdatedAt(now);
            conversationRepository.save(conversation);
        }
    }

    /**
     * Records a canvas version ("conscious point") if the change warrants one. AI/assistant edits
     * are always recorded as a fresh point. For user edits, a rapid autosave burst collapses into a
     * single point by overwriting the previously recorded version in place until a typed-gap of
     * {@value CANVAS_VERSION_GAP} has passed; only then a new version point is created.
     */
    private void recordCanvasVersionIfConscious(String conversationId, String markdown, String updatedBy, Instant now) {
        CanvasVersionEntity previous = canvasVersionRepository
                .findTopByConversationIdOrderByVersionDesc(conversationId)
                .orElse(null);
        if (previous == null) {
            recordCanvasVersion(conversationId, markdown, updatedBy, now);
            return;
        }
        // During a user autosave burst (within the gap), keep updating the newest version in place
        // instead of creating an entry per keystroke/autosave tick.
        if ("user".equals(updatedBy)
                && Duration.between(previous.getCreatedAt(), now).compareTo(CANVAS_VERSION_GAP) < 0) {
            previous.setCanvasMarkdown(markdown);
            previous.setUpdatedBy(updatedBy);
            previous.setCreatedAt(now);
            canvasVersionRepository.save(previous);
            return;
        }
        recordCanvasVersion(conversationId, markdown, updatedBy, now);
    }

    /** Always records a canvas version as a fresh point, without a typed-gap check. */
    private void recordCanvasVersion(String conversationId, String markdown, String updatedBy, Instant now) {
        CanvasVersionEntity previous = canvasVersionRepository
                .findTopByConversationIdOrderByVersionDesc(conversationId)
                .orElse(null);
        int nextVersion = previous == null ? 1 : previous.getVersion() + 1;
        CanvasVersionEntity entity = new CanvasVersionEntity();
        entity.setConversationId(conversationId);
        entity.setVersion(nextVersion);
        entity.setCanvasMarkdown(markdown);
        entity.setUpdatedBy(updatedBy);
        entity.setCreatedAt(now);
        canvasVersionRepository.save(entity);
    }

    @Transactional(readOnly = true)
    public List<CanvasVersionEntity> listCanvasVersions(String conversationId) {
        getConversationOrThrow(conversationId);
        return canvasVersionRepository.findByConversationIdOrderByVersionDesc(conversationId);
    }

    @Transactional(readOnly = true)
    public CanvasVersionEntity getCanvasVersionOrThrow(String conversationId, int version) {
        getConversationOrThrow(conversationId);
        return canvasVersionRepository.findByConversationIdAndVersion(conversationId, version)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Canvas version not found"));
    }

    /**
     * Restores a recorded canvas version as the current working version. The current working state
     * is implicitly saved as a new version point first (so restoring never discards it), then the
     * restored content is written back and recorded as a new version point — history is never
     * rewritten.
     */
    @Transactional
    public ConversationEntity restoreCanvasVersion(String conversationId, int version) {
        CanvasVersionEntity versionEntity = getCanvasVersionOrThrow(conversationId, version);
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        // Implicit save of the current working state before it is overwritten.
        Instant now = clock.instant();
        String currentMarkdown = conversation.getCanvasMarkdown();
        if (currentMarkdown != null && !currentMarkdown.isBlank()
                && !Objects.equals(currentMarkdown, versionEntity.getCanvasMarkdown())) {
            recordCanvasVersion(conversationId, currentMarkdown, conversation.getCanvasUpdatedBy(), now);
        }
        String updatedBy = versionEntity.getUpdatedBy().startsWith("ai:") ? "ai:restore" : "user";
        return updateCanvasForceNewVersion(conversationId, versionEntity.getCanvasMarkdown(), updatedBy);
    }

    /** Sets or clears (null/blank) the user label of a recorded canvas version. */
    @Transactional
    public CanvasVersionEntity updateCanvasVersionLabel(String conversationId, int version, String label) {
        CanvasVersionEntity entity = getCanvasVersionOrThrow(conversationId, version);
        entity.setLabel(label == null || label.isBlank() ? null : label.trim());
        return canvasVersionRepository.save(entity);
    }

    @Transactional
    public void clearCanvasHistory(String conversationId) {
        getConversationOrThrow(conversationId);
        canvasVersionRepository.deleteByConversationId(conversationId);
    }

    @Transactional
    public ConversationEntity setSearchAgentEnabled(String conversationId, boolean enabled) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        conversation.setSearchAgentEnabled(enabled);
        conversation.setUpdatedAt(Support.now());
        return conversationRepository.save(conversation);
    }

    @Transactional
    public ConversationEntity setFavorite(String conversationId, boolean favorite) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        conversation.setFavorite(favorite);
        return conversationRepository.save(conversation);
    }

    /**
     * Set the per-conversation chat provider override. Blank or {@code "auto"} clears the override,
     * meaning the global/server default applies. Null/blank is stored as {@code null}.
     */
    @Transactional
    public ConversationEntity setProvider(String conversationId, String provider) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        conversation.setProvider(provider);
        conversation.setUpdatedAt(Support.now());
        return conversationRepository.save(conversation);
    }

    @Transactional
    public ConversationEntity updateMemorySettings(
            String conversationId,
            MemoryScope memoryScope,
            boolean automaticMemoryRead,
            boolean memoryWriteEnabled
    ) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        applyMemorySettings(conversation, memoryScope, automaticMemoryRead, memoryWriteEnabled);
        conversation.setUpdatedAt(Support.now());
        return conversationRepository.save(conversation);
    }

    public void applyMemorySettings(
            ConversationEntity conversation,
            MemoryScope memoryScope,
            boolean automaticMemoryRead,
            boolean memoryWriteEnabled
    ) {
        MemoryScope scope = memoryScope == null ? MemoryScope.NONE : memoryScope;
        conversation.setMemoryScope(scope);
        if (scope == MemoryScope.NONE) {
            conversation.setAutomaticMemoryRead(false);
            conversation.setMemoryWriteEnabled(false);
            return;
        }
        conversation.setAutomaticMemoryRead(automaticMemoryRead);
        conversation.setMemoryWriteEnabled(memoryWriteEnabled);
    }

    @Transactional
    public MessageEntity appendMessage(
            ConversationEntity conversation,
            String role,
            String content,
            Long parentId,
            boolean activate,
            MessageMetadata metadata,
            List<ToolCallSpec> toolCalls,
            String toolCallId,
            String toolName
    ) {
        Instant now = Support.now();
        MessageEntity message = new MessageEntity();
        message.setConversation(conversation);
        message.setParentId(parentId);
        message.setRole(role);
        message.setContent(content);
        message.setMetadata(metadata == null ? MessageMetadata.empty() : metadata);
        message.setToolCalls(toolCalls == null ? List.of() : toolCalls);
        message.setToolCallId(toolCallId);
        message.setToolName(toolName);
        message.setCreatedAt(now);
        MessageEntity saved = messageRepository.save(message);
        if (activate) {
            if (parentId == null) {
                conversation.setRootMessageId(saved.getId());
            } else {
                messageRepository.findById(parentId).ifPresent(parent -> {
                    parent.setActiveChildId(saved.getId());
                    messageRepository.save(parent);
                });
            }
        }
        conversation.setUpdatedAt(now);
        conversationRepository.save(conversation);
        return saved;
    }

    @Transactional
    public void seedDatetimeToolCall(ConversationEntity conversation) {
        String toolCallId = "call_" + UUID.randomUUID().toString().replace("-", "");
        List<ToolCallSpec> toolCalls = List.of(ToolCallSpec.of(toolCallId, "current_datetime", "{}"));
        MessageEntity assistant = appendMessage(conversation, "assistant", "", null, true, MessageMetadata.empty(), toolCalls, null, null);
        appendMessage(
                conversation,
                "tool",
                Support.currentDateTimeString(),
                assistant.getId(),
                true,
                MessageMetadata.empty(),
                List.of(),
                toolCallId,
                "current_datetime"
        );
    }

    @Transactional(readOnly = true)
    public List<MessageEntity> activePath(ConversationEntity conversation) {
        List<MessageEntity> messages = messageRepository.findByConversation_IdOrderByIdAsc(conversation.getId());
        if (messages.isEmpty()) {
            return List.of();
        }
        Map<Long, MessageEntity> byId = new HashMap<>();
        Map<Long, List<MessageEntity>> childrenByParent = new HashMap<>();
        for (MessageEntity message : messages) {
            byId.put(message.getId(), message);
            if (message.getParentId() != null) {
                childrenByParent.computeIfAbsent(message.getParentId(), ignored -> new ArrayList<>()).add(message);
            }
        }
        Long currentId = conversation.getRootMessageId();
        if (currentId == null) {
            currentId = messages.get(0).getId();
        }
        List<MessageEntity> path = new ArrayList<>();
        while (currentId != null) {
            MessageEntity current = byId.get(currentId);
            if (current == null) {
                break;
            }
            path.add(current);
            Long nextId = current.getActiveChildId();
            if (nextId == null) {
                List<MessageEntity> children = childrenByParent.get(currentId);
                if (children == null || children.isEmpty()) {
                    break;
                }
                nextId = children.get(children.size() - 1).getId();
            }
            if (Objects.equals(nextId, currentId)) {
                break;
            }
            currentId = nextId;
        }
        return path;
    }

    @Transactional(readOnly = true)
    public List<MessageEntity> allMessages(String conversationId) {
        return messageRepository.findByConversation_IdOrderByIdAsc(conversationId);
    }

    @Transactional
    public MessageEntity findEditableMessage(String conversationId, Integer editFromIndex, Long editMessageId) {
        List<MessageEntity> activeMessages = getConversationViewOrThrow(conversationId).activeMessages();
        MessageEntity target;
        if (editMessageId != null) {
            target = activeMessages.stream()
                    .filter(message -> Objects.equals(message.getId(), editMessageId))
                    .findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Edit target not found"));
        } else {
            if (editFromIndex == null || editFromIndex < 0 || editFromIndex >= activeMessages.size()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Edit target is out of range");
            }
            target = activeMessages.get(editFromIndex);
        }
        if (!"user".equals(target.getRole()) && !"assistant".equals(target.getRole())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only user or assistant messages can be edited");
        }
        return target;
    }

    @Transactional
    public ConversationEntity interruptLastAssistant(String conversationId, String spokenText) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        List<MessageEntity> path = activePath(conversation);
        Optional<MessageEntity> targetOpt = path.stream().filter(message -> "assistant".equals(message.getRole())).reduce((first, second) -> second);
        MessageEntity target = targetOpt.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No assistant message to interrupt"));
        String normalized = spokenText == null ? "" : spokenText.strip();
        if (normalized.split("\\s+").length < 5) {
            Long parentId = target.getParentId();
            messageRepository.delete(target);
            if (parentId != null) {
                messageRepository.findById(parentId).ifPresent(parent -> {
                    parent.setActiveChildId(null);
                    messageRepository.save(parent);
                });
            }
        } else {
            target.setContent(normalized + "...");
            messageRepository.save(target);
        }
        conversation.setUpdatedAt(Support.now());
        return conversationRepository.save(conversation);
    }

    @Transactional
    public ConversationEntity selectUserMessage(String conversationId, long messageId) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        MessageEntity message = messageRepository.findById(messageId)
                .filter(item -> item.getConversation().getId().equals(conversationId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message not found"));
        if (!"user".equals(message.getRole())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only user messages can be selected");
        }
        if (message.getParentId() == null) {
            conversation.setRootMessageId(message.getId());
        } else {
            MessageEntity parent = messageRepository.findById(message.getParentId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message not found"));
            parent.setActiveChildId(message.getId());
            messageRepository.save(parent);
        }
        conversation.setUpdatedAt(Support.now());
        return conversationRepository.save(conversation);
    }

    @Transactional
    public ConversationEntity replaceWithCompactMessage(String conversationId, String content) {
        ConversationEntity conversation = getConversationOrThrow(conversationId);
        messageRepository.deleteByConversation_Id(conversationId);
        MessageEntity root = appendMessage(conversation, "user", "What did we talk about?", null, true, MessageMetadata.empty(), List.of(), null, null);
        appendMessage(conversation, "assistant", content, root.getId(), true, MessageMetadata.empty(), List.of(), null, null);
        conversation.setRootMessageId(root.getId());
        return conversationRepository.save(conversation);
    }

    /**
     * Edits an assistant message by appending a new assistant message (the edited text) branching
     * from the message preceding the target, then reattaching the target's following messages
     * (its active child chain) to the new node so the rest of the conversation is preserved
     * instead of being cut off. Returns the new edited message.
     */
    @Transactional
    public MessageEntity editAssistantMessage(String conversationId, Integer editFromIndex, Long editMessageId, String newContent) {
        MessageEntity target = findEditableMessage(conversationId, editFromIndex, editMessageId);
        if (!"assistant".equals(target.getRole())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only assistant messages can be edited this way");
        }
        MessageEntity edited = appendMessage(
                target.getConversation(),
                "assistant",
                newContent,
                target.getParentId(),
                true,
                target.getMetadata(),
                List.of(),
                null,
                null
        );
        if (target.getActiveChildId() != null) {
            edited.setActiveChildId(target.getActiveChildId());
            messageRepository.save(edited);
        }
        return edited;
    }

    /** Stores the replayable output items of a generated assistant message; no-op when there are none. */
    @Transactional
    public void attachReplayItems(MessageEntity message, List<JsonNode> replayItems) {
        if (replayItems == null || replayItems.isEmpty()) {
            return;
        }
        message.setReasoningItems(JsonSupport.write(replayItems));
        messageRepository.save(message);
    }

    public record BranchInfo(int branchIndex, int branchCount, Long branchPrevId, Long branchNextId) { }

    @Transactional(readOnly = true)
    public Map<Long, BranchInfo> branchInfo(String conversationId) {
        List<MessageEntity> messages = allMessages(conversationId);
        Map<Long, List<MessageEntity>> userChildrenByParent = new HashMap<>();
        for (MessageEntity message : messages) {
            if ("user".equals(message.getRole())) {
                userChildrenByParent.computeIfAbsent(message.getParentId(), ignored -> new ArrayList<>()).add(message);
            }
        }
        Map<Long, BranchInfo> result = new HashMap<>();
        for (List<MessageEntity> siblings : userChildrenByParent.values()) {
            siblings.sort(Comparator.comparing(MessageEntity::getId));
            for (int index = 0; index < siblings.size(); index++) {
                MessageEntity message = siblings.get(index);
                Long prev = index > 0 ? siblings.get(index - 1).getId() : null;
                Long next = index + 1 < siblings.size() ? siblings.get(index + 1).getId() : null;
                result.put(message.getId(), new BranchInfo(index + 1, siblings.size(), prev, next));
            }
        }
        return result;
    }
}

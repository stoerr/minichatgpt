package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.stoerr.minichatgpt.ai.ChatClientFacade;
import net.stoerr.minichatgpt.ai.ChatCompletionClientFactory;
import net.stoerr.minichatgpt.ai.SearchAgentClient;
import net.stoerr.minichatgpt.ai.TitleGenerator;
import net.stoerr.minichatgpt.dto.ChatRequestDto;
import net.stoerr.minichatgpt.dto.ChatResponseDto;
import net.stoerr.minichatgpt.dto.ConversationTitleDto;
import net.stoerr.minichatgpt.dto.TokenUsage;
import net.stoerr.minichatgpt.mapper.ApiTimeMapper;
import net.stoerr.minichatgpt.mapper.ConversationMapper;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import net.stoerr.minichatgpt.model.ProjectEntity;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Orchestrates the main chat request and response flow.
 */
@Service
public class ChatService {

    private final ChatClientFacade chatClientFacade;
    private final ChatCompletionClientFactory chatCompletionClientFactory;
    private final ConversationService conversationService;
    private final ProjectService projectService;
    private final DocumentSearchService documentSearchService;
    private final SearchAgentClient searchAgentClient;
    private final TitleGenerationService titleGenerationService;
    private final TitleGenerator titleGenerator;
    private final MemoryService memoryService;
    private final PromptAssemblyService promptAssemblyService;
    private final ToolExecutionService toolExecutionService;
    private final ConversationMapper conversationMapper;
    private final ModelLoggingService modelLoggingService;
    private final ApiTimeMapper timeMapper;

    public ChatService(
            ChatClientFacade chatClientFacade,
            ChatCompletionClientFactory chatCompletionClientFactory,
            ConversationService conversationService,
            ProjectService projectService,
            DocumentSearchService documentSearchService,
            SearchAgentClient searchAgentClient,
            TitleGenerationService titleGenerationService,
            TitleGenerator titleGenerator,
            MemoryService memoryService,
            PromptAssemblyService promptAssemblyService,
            ToolExecutionService toolExecutionService,
            ConversationMapper conversationMapper,
            ModelLoggingService modelLoggingService,
            ApiTimeMapper timeMapper
    ) {
        this.chatClientFacade = chatClientFacade;
        this.chatCompletionClientFactory = chatCompletionClientFactory;
        this.conversationService = conversationService;
        this.projectService = projectService;
        this.documentSearchService = documentSearchService;
        this.searchAgentClient = searchAgentClient;
        this.titleGenerationService = titleGenerationService;
        this.titleGenerator = titleGenerator;
        this.memoryService = memoryService;
        this.promptAssemblyService = promptAssemblyService;
        this.toolExecutionService = toolExecutionService;
        this.conversationMapper = conversationMapper;
        this.modelLoggingService = modelLoggingService;
        this.timeMapper = timeMapper;
    }

    @Transactional
    public ChatResponseDto chat(ChatRequestDto request) {
        String conversationId = request.conversationId();
        if ((request.editFromIndex() != null || request.editMessageId() != null) && conversationId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot edit a message in a new conversation");
        }
        boolean isNewConversation = conversationId == null || conversationId.isBlank();
        ChatContext chatContext = prepareChatContext(request);
        ConversationEntity conversation = chatContext.conversation();
        ProjectEntity project = chatContext.project();

        if ("assistant".equals(chatContext.editTargetRole())) {
            // Editing an assistant message: replace it with the edited text (kept as an assistant
            // message) and preserve the rest of the conversation instead of regenerating or cutting off.
            conversationService.editAssistantMessage(
                    conversation.getId(), request.editFromIndex(), request.editMessageId(), request.message());
            return buildResponse(conversation.getId(), request.message(), null, new ToolExecutionService.CanvasUpdateState());
        }

        MessageEntity userMessage = conversationService.appendMessage(
                conversation,
                "user",
                request.message(),
                chatContext.parentId(),
                true,
                MessageMetadata.empty(),
                List.of(),
                null,
                null
        );

        ConversationView history = conversationService.getConversationViewOrThrow(conversation.getId());
        ToolExecutionService.ToolContext toolContext = toolExecutionService.createToolContext();
        toolExecutionService.registerCurrentDatetime(toolContext);
        if (documentSearchService.projectHasDocuments(project.getId())) {
            toolExecutionService.registerDocumentSearch(toolContext, documentSearchService, project.getId());
        }
        ToolExecutionService.CanvasUpdateState canvasUpdateState = new ToolExecutionService.CanvasUpdateState();
        if (!Boolean.FALSE.equals(request.canvasEnabled()) && Boolean.TRUE.equals(request.canvasAiEditEnabled())) {
            toolExecutionService.registerCanvasUpdate(toolContext, conversationService, conversation.getId(), canvasUpdateState);
        }
        if (memoryService.memoryEnabled(history.conversation())) {
            toolExecutionService.registerMemoryTools(toolContext, memoryService, history.conversation());
        }
        List<SearchToolRun> searchRuns = Collections.synchronizedList(new ArrayList<>());
        if (history.conversation().isSearchAgentEnabled() && searchAgentClient.isConfigured()) {
            toolExecutionService.registerSearchAgent(toolContext, searchAgentClient, searchRuns);
        }
        String memoryPrompt = memoryService.formatTemporarySystemMessage(
                memoryService.automaticRead(history.conversation(), request.message())
        );

        Prompt prompt = new Prompt(promptAssemblyService.buildPrompt(
                project,
                history.conversation(),
                history.activeMessages(),
                request,
                toolContext.toolObjects(),
                memoryPrompt
        ));
        modelLoggingService.write("chat-prompt-" + conversation.getId() + ".txt", prompt.toString());
        // Per-conversation provider override wins over the browser's global override.
        String provider = conversation.getProvider() != null ? conversation.getProvider() : request.provider();
        ChatClientFacade facade = chatTypeFacade(provider);
        var generation = facade.generateReply(prompt, toolContext.toolObjects());
        String reply = generation.text();
        modelLoggingService.write("chat-reply-" + conversation.getId() + ".txt", reply);

        MessageMetadata metadata = new MessageMetadata(searchRuns);
        MessageEntity assistantMessage = conversationService.appendMessage(
                conversationService.getConversationOrThrow(conversation.getId()),
                "assistant",
                reply,
                userMessage.getId(),
                true,
                metadata,
                List.of(),
                null,
                null
        );

        conversationService.attachReplayItems(assistantMessage, generation.replayItems());

        if (isNewConversation) {
            applyGeneratedTitle(conversation.getId(), request.message(), reply);
        }

        return buildResponse(conversation.getId(), reply, generation.usage(), canvasUpdateState);
    }

    /**
     * Regenerates the AI title from the first user message and first assistant reply of the active path.
     * Keeps the current title if generation yields nothing.
     */
    @Transactional
    public ConversationTitleDto regenerateTitle(String conversationId) {
        ConversationView view = conversationService.getConversationViewOrThrow(conversationId);
        String currentTitle = view.conversation().getTitle();
        String userMessage = null;
        String reply = null;
        for (MessageEntity message : view.activeMessages()) {
            if (userMessage == null) {
                if ("user".equals(message.getRole())) {
                    userMessage = message.getContent();
                }
            } else if ("assistant".equals(message.getRole())) {
                reply = message.getContent();
                break;
            }
        }
        if (userMessage == null) {
            return new ConversationTitleDto(currentTitle);
        }
        String title = titleGenerator.generateTitle(userMessage, reply == null ? "" : reply);
        if (title == null || title.isBlank()) {
            return new ConversationTitleDto(currentTitle);
        }
        conversationService.renameConversation(conversationId, title);
        return new ConversationTitleDto(title);
    }

    /**
     * Replaces the local fallback title of a new conversation with an LLM-generated one.
     * Keeps the fallback title if generation yields nothing.
     */
    private void applyGeneratedTitle(String conversationId, String userMessage, String reply) {
        String title = titleGenerator.generateTitle(userMessage, reply);
        if (title != null && !title.isBlank()) {
            conversationService.renameConversation(conversationId, title);
        }
    }

    private ChatContext prepareChatContext(ChatRequestDto request) {
        String conversationId = request.conversationId();
        ConversationEntity conversation = resolveConversation(request, conversationId);
        ProjectEntity project = conversation.getProject();
        if (request.canvasMarkdown() != null
                && !request.canvasMarkdown().equals(conversation.getCanvasMarkdown() == null ? "" : conversation.getCanvasMarkdown())) {
            conversation = conversationService.updateCanvas(conversation.getId(), request.canvasMarkdown(), "user");
        }
        if (request.searchAgentEnabled() != null) {
            conversation = conversationService.setSearchAgentEnabled(conversation.getId(), request.searchAgentEnabled());
        }
        if (request.memoryScope() != null || request.automaticMemoryRead() != null || request.memoryWriteEnabled() != null) {
            conversationService.applyMemorySettings(
                    conversation,
                    request.memoryScope() == null ? conversation.getMemoryScope() : request.memoryScope(),
                    request.automaticMemoryRead() == null ? conversation.isAutomaticMemoryRead() : request.automaticMemoryRead(),
                    request.memoryWriteEnabled() == null ? conversation.isMemoryWriteEnabled() : request.memoryWriteEnabled()
            );
        }
        return new ChatContext(conversation, project, resolveParentId(request, conversation),
                resolveEditTargetRole(request, conversation));
    }

    private ConversationEntity resolveConversation(ChatRequestDto request, String conversationId) {
        if (conversationId != null && !conversationId.isBlank()) {
            return conversationService.getConversationOrThrow(conversationId);
        }
        String projectId = request.projectId() == null || request.projectId().isBlank()
                ? DatabaseInitializationService.DEFAULT_PROJECT_ID
                : request.projectId();
        projectService.getProjectOrThrow(projectId);
        String title = titleGenerationService.titleFor(request.message());
        ConversationEntity conversation = conversationService.createConversation(projectId, title);
        conversationService.applyMemorySettings(
                conversation,
                request.memoryScope() == null ? MemoryScope.NONE : request.memoryScope(),
                Boolean.TRUE.equals(request.automaticMemoryRead()),
                Boolean.TRUE.equals(request.memoryWriteEnabled())
        );
        conversationService.seedDatetimeToolCall(conversation);
        return conversation;
    }

    private Long resolveParentId(ChatRequestDto request, ConversationEntity conversation) {
        if (request.editFromIndex() != null || request.editMessageId() != null) {
            MessageEntity target = conversationService.findEditableMessage(conversation.getId(), request.editFromIndex(), request.editMessageId());
            return target.getParentId();
        }
        List<MessageEntity> activeMessages = conversationService.getConversationViewOrThrow(conversation.getId()).activeMessages();
        if (activeMessages.isEmpty()) {
            return null;
        }
        return activeMessages.get(activeMessages.size() - 1).getId();
    }

    /**
     * Role of the message being edited, if this request is an edit. Used so an edited assistant
     * message stays an assistant message instead of being turned into a user message.
     */
    private String resolveEditTargetRole(ChatRequestDto request, ConversationEntity conversation) {
        if (request.editFromIndex() == null && request.editMessageId() == null) {
            return null;
        }
        MessageEntity target = conversationService.findEditableMessage(conversation.getId(), request.editFromIndex(), request.editMessageId());
        return target.getRole();
    }

    /**
     * The browser may request a specific chat provider ("openai" / "anthropic") via
     * {@code request.provider()}; that override applies only to the main chat, never to document
     * summarization or advisor analysis, which keep the server-default {@link #chatClientFacade}.
     * Falls back to the server-default whenever the provider is absent, "auto" or unknown.
     */
    private ChatClientFacade chatTypeFacade(String provider) {
        ChatClientFacade facade = chatCompletionClientFactory.clientFor(provider);
        return facade != null ? facade : chatClientFacade;
    }

    private ChatResponseDto buildResponse(String conversationId, String reply, TokenUsage usage,
            ToolExecutionService.CanvasUpdateState canvasUpdateState) {
        ConversationView updatedView = conversationService.getConversationViewOrThrow(conversationId);
        return new ChatResponseDto(
                updatedView.conversation().getId(),
                updatedView.conversation().getTitle(),
                updatedView.conversation().getUpdatedAt().toString(),
                updatedView.conversation().getProject().getId(),
                updatedView.conversation().isFavorite(),
                reply,
                conversationMapper.toDetail(updatedView, conversationService.branchInfo(conversationId)).messages(),
                updatedView.conversation().isSearchAgentEnabled(),
                updatedView.conversation().getMemoryScope(),
                updatedView.conversation().isAutomaticMemoryRead(),
                updatedView.conversation().isMemoryWriteEnabled(),
                updatedView.conversation().getProvider(),
                updatedView.conversation().getCanvasMarkdown(),
                canvasUpdateState.getUpdatedBy(),
                timeMapper.format(updatedView.conversation().getCanvasUpdatedAt()),
                usage
        );
    }

    private record ChatContext(ConversationEntity conversation, ProjectEntity project, Long parentId, String editTargetRole) { }
}

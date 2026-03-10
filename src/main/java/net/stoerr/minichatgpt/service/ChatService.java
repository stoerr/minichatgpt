package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.stoerr.minichatgpt.ai.ChatClientFacade;
import net.stoerr.minichatgpt.ai.SearchAgentClient;
import net.stoerr.minichatgpt.dto.ChatRequestDto;
import net.stoerr.minichatgpt.dto.ChatResponseDto;
import net.stoerr.minichatgpt.mapper.ConversationMapper;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ChatService {

    private final ChatClientFacade chatClientFacade;
    private final ConversationService conversationService;
    private final ProjectService projectService;
    private final DocumentSearchService documentSearchService;
    private final SearchAgentService searchAgentService;
    private final SearchAgentClient searchAgentClient;
    private final TitleGenerationService titleGenerationService;
    private final PromptAssemblyService promptAssemblyService;
    private final ToolExecutionService toolExecutionService;
    private final ConversationMapper conversationMapper;
    private final ModelLoggingService modelLoggingService;

    public ChatService(
            ChatClientFacade chatClientFacade,
            ConversationService conversationService,
            ProjectService projectService,
            DocumentSearchService documentSearchService,
            SearchAgentService searchAgentService,
            SearchAgentClient searchAgentClient,
            TitleGenerationService titleGenerationService,
            PromptAssemblyService promptAssemblyService,
            ToolExecutionService toolExecutionService,
            ConversationMapper conversationMapper,
            ModelLoggingService modelLoggingService
    ) {
        this.chatClientFacade = chatClientFacade;
        this.conversationService = conversationService;
        this.projectService = projectService;
        this.documentSearchService = documentSearchService;
        this.searchAgentService = searchAgentService;
        this.searchAgentClient = searchAgentClient;
        this.titleGenerationService = titleGenerationService;
        this.promptAssemblyService = promptAssemblyService;
        this.toolExecutionService = toolExecutionService;
        this.conversationMapper = conversationMapper;
        this.modelLoggingService = modelLoggingService;
    }

    @Transactional
    public ChatResponseDto chat(ChatRequestDto request) {
        String conversationId = request.conversationId();
        ConversationEntity conversation;
        ProjectEntity project;
        if ((request.editFromIndex() != null || request.editMessageId() != null) && conversationId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot edit a message in a new conversation");
        }
        if (conversationId == null || conversationId.isBlank()) {
            String projectId = request.projectId() == null || request.projectId().isBlank()
                    ? DatabaseInitializationService.DEFAULT_PROJECT_ID
                    : request.projectId();
            project = projectService.getProjectOrThrow(projectId);
            String title = titleGenerationService.titleFor(request.message());
            conversation = conversationService.createConversation(projectId, title);
            conversationService.seedDatetimeToolCall(conversation);
        } else {
            conversation = conversationService.getConversationOrThrow(conversationId);
            project = conversation.getProject();
        }

        if (request.canvasMarkdown() != null) {
            conversation = conversationService.updateCanvas(conversation.getId(), request.canvasMarkdown(), "user");
        }
        if (request.searchAgentEnabled() != null) {
            conversation = conversationService.setSearchAgentEnabled(conversation.getId(), request.searchAgentEnabled());
        }

        Long parentId = null;
        if (request.editFromIndex() != null || request.editMessageId() != null) {
            MessageEntity target = conversationService.findEditableMessage(conversation.getId(), request.editFromIndex(), request.editMessageId());
            parentId = target.getParentId();
        } else {
            List<MessageEntity> activeMessages = conversationService.getConversationViewOrThrow(conversation.getId()).activeMessages();
            if (!activeMessages.isEmpty()) {
                parentId = activeMessages.get(activeMessages.size() - 1).getId();
            }
        }

        MessageEntity userMessage = conversationService.appendMessage(
                conversation,
                "user",
                request.message(),
                parentId,
                true,
                Map.of(),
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
        List<Map<String, String>> searchRuns = new ArrayList<>();
        if (history.conversation().isSearchAgentEnabled() && searchAgentService.isConfigured()) {
            toolExecutionService.registerSearchAgent(toolContext, searchAgentClient, searchRuns);
        }

        Prompt prompt = new Prompt(promptAssemblyService.buildPrompt(
                project,
                history.conversation(),
                history.activeMessages(),
                request,
                toolContext.instructions()
        ));
        modelLoggingService.write("chat-prompt-" + conversation.getId() + ".txt", prompt.toString());
        String reply = chatClientFacade.generateReply(prompt, toolContext.toolObjects());
        modelLoggingService.write("chat-reply-" + conversation.getId() + ".txt", reply);

        Map<String, Object> metadata = new LinkedHashMap<>();
        if (!searchRuns.isEmpty()) {
            metadata.put("search_tool_runs", searchRuns);
        }
        conversationService.appendMessage(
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

        ConversationView updatedView = conversationService.getConversationViewOrThrow(conversation.getId());
        ChatResponseDto response = new ChatResponseDto(
                updatedView.conversation().getId(),
                updatedView.conversation().getTitle(),
                updatedView.conversation().getUpdatedAt().toString(),
                updatedView.conversation().getProject().getId(),
                reply,
                conversationMapper.toDetail(updatedView, conversationService.branchInfo(conversation.getId())).messages(),
                updatedView.conversation().isSearchAgentEnabled(),
                updatedView.conversation().getCanvasMarkdown(),
                canvasUpdateState.getUpdatedBy()
        );
        return response;
    }
}

package net.stoerr.minichatgpt.controller;

import jakarta.validation.Valid;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import net.stoerr.minichatgpt.dto.CanvasStateDto;
import net.stoerr.minichatgpt.dto.CanvasVersionDto;
import net.stoerr.minichatgpt.dto.CanvasVersionLabelRequestDto;
import net.stoerr.minichatgpt.dto.CanvasDocumentLoadRequestDto;
import net.stoerr.minichatgpt.dto.CanvasDocumentUploadRequestDto;
import net.stoerr.minichatgpt.dto.CanvasUpdateRequestDto;
import net.stoerr.minichatgpt.dto.ConversationDetailDto;
import net.stoerr.minichatgpt.dto.ConversationFavoriteDto;
import net.stoerr.minichatgpt.dto.ConversationMemorySettingsDto;
import net.stoerr.minichatgpt.dto.ConversationProviderDto;
import net.stoerr.minichatgpt.dto.ConversationSummaryDto;
import net.stoerr.minichatgpt.dto.InterruptAssistantRequestDto;
import net.stoerr.minichatgpt.dto.MessageBranchSelectDto;
import net.stoerr.minichatgpt.dto.MoveConversationRequestDto;
import net.stoerr.minichatgpt.dto.RenameConversationRequestDto;
import net.stoerr.minichatgpt.dto.SearchAgentStatusDto;
import net.stoerr.minichatgpt.dto.SearchAgentToggleDto;
import net.stoerr.minichatgpt.ai.SearchAgentClient;
import net.stoerr.minichatgpt.mapper.ApiTimeMapper;
import net.stoerr.minichatgpt.mapper.ConversationMapper;
import net.stoerr.minichatgpt.mapper.DocumentMapper;
import net.stoerr.minichatgpt.model.CanvasVersionEntity;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.DocumentEntity;
import net.stoerr.minichatgpt.service.CanvasConflictException;
import net.stoerr.minichatgpt.service.ConversationService;
import net.stoerr.minichatgpt.service.ConversationExportService;
import net.stoerr.minichatgpt.service.ConversationSummaryService;
import net.stoerr.minichatgpt.service.ConversationView;
import net.stoerr.minichatgpt.service.DocumentService;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Exposes conversation management and branching endpoints.
 */
@RestController
@Validated
public class ConversationController {

    private final ConversationService conversationService;
    private final ConversationMapper conversationMapper;
    private final ConversationSummaryService summaryService;
    private final SearchAgentClient searchAgentClient;
    private final ApiTimeMapper timeMapper;
    private final DocumentService documentService;
    private final DocumentMapper documentMapper;
    private final MiniChatGptProperties properties;
    private final ConversationExportService conversationExportService;

    public ConversationController(
            ConversationService conversationService,
            ConversationMapper conversationMapper,
            ConversationSummaryService summaryService,
            SearchAgentClient searchAgentClient,
            ApiTimeMapper timeMapper,
            DocumentService documentService,
            DocumentMapper documentMapper,
            MiniChatGptProperties properties,
            ConversationExportService conversationExportService
    ) {
        this.conversationService = conversationService;
        this.conversationMapper = conversationMapper;
        this.summaryService = summaryService;
        this.searchAgentClient = searchAgentClient;
        this.timeMapper = timeMapper;
        this.documentService = documentService;
        this.documentMapper = documentMapper;
        this.properties = properties;
        this.conversationExportService = conversationExportService;
    }

    @GetMapping("/api/conversations")
    public List<ConversationSummaryDto> listConversations(
            @RequestParam(required = false) String projectId,
            @RequestParam(name = "project_id", required = false) String legacyProjectId
    ) {
        String effectiveProjectId = projectId != null && !projectId.isBlank() ? projectId : legacyProjectId;
        return conversationService.listConversations(effectiveProjectId).stream().map(conversationMapper::toSummary).toList();
    }

    @GetMapping("/api/conversations/{conversationId}")
    public ConversationDetailDto conversationDetail(@PathVariable String conversationId) {
        conversationService.purgeExpiredCanvasVersions(conversationId);
        return detail(conversationId);
    }

    @PutMapping("/api/conversations/{conversationId}/canvas")
    public ResponseEntity<CanvasStateDto> updateCanvas(@PathVariable String conversationId, @Valid @RequestBody CanvasUpdateRequestDto payload) {
        try {
            Instant base = parseBaseCanvasUpdatedAt(payload.baseCanvasUpdatedAt());
            ConversationEntity conversation = conversationService.updateCanvas(
                    conversationId,
                    payload.canvasMarkdown() == null ? "" : payload.canvasMarkdown(),
                    "user",
                    base);
            return ResponseEntity.ok(canvasState(conversation));
        } catch (CanvasConflictException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(canvasState(e.getCurrent()));
        }
    }

    /** Parses the optional ISO-8601 base timestamp; null or unparseable means "no conflict check". */
    private Instant parseBaseCanvasUpdatedAt(String base) {
        if (base == null || base.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(base);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    @PostMapping("/api/conversations/{conversationId}/canvas/upload")
    public CanvasStateDto uploadCanvasToDocument(
            @PathVariable String conversationId,
            @Valid @RequestBody CanvasDocumentUploadRequestDto payload
    ) {
        ConversationEntity conversation = conversationService.getConversationOrThrow(conversationId);
        DocumentEntity document = documentService.saveCanvasDocument(
                conversation.getProject().getId(),
                payload.documentId(),
                payload.newDocumentName(),
                conversation.getCanvasMarkdown(),
                properties.getSync().getMaxFileBytes()
        );
        return canvasState(conversationService.setLinkedDocument(conversationId, document.getId()));
    }

    @PostMapping("/api/conversations/{conversationId}/canvas/load")
    public CanvasStateDto loadCanvasFromDocument(
            @PathVariable String conversationId,
            @Valid @RequestBody CanvasDocumentLoadRequestDto payload
    ) {
        ConversationEntity conversation = conversationService.getConversationOrThrow(conversationId);
        DocumentEntity document = documentService.getDocumentOrThrow(conversation.getProject().getId(), payload.documentId().trim());
        return canvasState(conversationService.updateCanvasAndLinkedDocument(
                conversationId,
                document.getContent(),
                "user",
                document.getId()
        ));
    }

    @GetMapping("/api/conversations/{conversationId}/canvas/versions")
    public List<CanvasVersionDto> listCanvasVersions(@PathVariable String conversationId) {
        return conversationService.listCanvasVersions(conversationId).stream()
                .map(this::canvasVersion)
                .toList();
    }

    @GetMapping("/api/conversations/{conversationId}/canvas/versions/{version}")
    public CanvasVersionDto getCanvasVersion(
            @PathVariable String conversationId,
            @PathVariable int version
    ) {
        return canvasVersion(conversationService.getCanvasVersionOrThrow(conversationId, version));
    }

    @PostMapping("/api/conversations/{conversationId}/canvas/versions/{version}/restore")
    public CanvasStateDto restoreCanvasVersion(
            @PathVariable String conversationId,
            @PathVariable int version
    ) {
        return canvasState(conversationService.restoreCanvasVersion(conversationId, version));
    }

    @PutMapping("/api/conversations/{conversationId}/canvas/versions/{version}/label")
    public CanvasVersionDto updateCanvasVersionLabel(
            @PathVariable String conversationId,
            @PathVariable int version,
            @Valid @RequestBody CanvasVersionLabelRequestDto payload
    ) {
        return canvasVersion(conversationService.updateCanvasVersionLabel(conversationId, version, payload.label()));
    }

    @DeleteMapping("/api/conversations/{conversationId}/canvas/versions")
    public ResponseEntity<Void> clearCanvasHistory(@PathVariable String conversationId) {
        conversationService.clearCanvasHistory(conversationId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/conversations/{conversationId}/rename")
    public ResponseEntity<Void> renameConversation(@PathVariable String conversationId, @Valid @RequestBody RenameConversationRequestDto payload) {
        conversationService.renameConversation(conversationId, payload.title());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/conversations/{conversationId}/search-agent")
    public SearchAgentStatusDto toggleSearchAgent(@PathVariable String conversationId, @RequestBody SearchAgentToggleDto payload) {
        if (payload.enabled() && !searchAgentClient.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search agent is not configured");
        }
        ConversationEntity conversation = conversationService.setSearchAgentEnabled(conversationId, payload.enabled());
        return new SearchAgentStatusDto(conversation.isSearchAgentEnabled());
    }

    @PostMapping("/api/conversations/{conversationId}/favorite")
    public ConversationFavoriteDto toggleFavorite(@PathVariable String conversationId, @RequestBody ConversationFavoriteDto payload) {
        ConversationEntity conversation = conversationService.setFavorite(conversationId, payload.favorite());
        return new ConversationFavoriteDto(conversation.isFavorite());
    }

    @PostMapping("/api/conversations/{conversationId}/memory-settings")
    public ConversationMemorySettingsDto updateMemorySettings(
            @PathVariable String conversationId,
            @Valid @RequestBody ConversationMemorySettingsDto payload
    ) {
        ConversationEntity conversation = conversationService.updateMemorySettings(
                conversationId,
                payload.memoryScope(),
                payload.automaticMemoryRead(),
                payload.memoryWriteEnabled()
        );
        return new ConversationMemorySettingsDto(
                conversation.getMemoryScope(),
                conversation.isAutomaticMemoryRead(),
                conversation.isMemoryWriteEnabled()
        );
    }

    @PostMapping("/api/conversations/{conversationId}/provider")
    public ConversationProviderDto updateProvider(
            @PathVariable String conversationId,
            @RequestBody ConversationProviderDto payload
    ) {
        ConversationEntity conversation = conversationService.setProvider(conversationId, payload.provider());
        return new ConversationProviderDto(conversation.getProvider());
    }

    @PostMapping("/api/conversations/{conversationId}/move")
    public ConversationDetailDto moveConversation(@PathVariable String conversationId, @Valid @RequestBody MoveConversationRequestDto payload) {
        conversationService.moveConversation(conversationId, payload.projectId().trim());
        return detail(conversationId);
    }

    @DeleteMapping("/api/conversations/{conversationId}")
    public ResponseEntity<Void> deleteConversation(@PathVariable String conversationId) {
        conversationService.deleteConversation(conversationId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/conversations/{conversationId}/export")
    public Map<String, Object> exportConversation(@PathVariable String conversationId) {
        return conversationExportService.exportChatCompletion(conversationId);
    }

    @PostMapping("/api/conversations/{conversationId}/interrupt")
    public ConversationDetailDto interruptConversation(@PathVariable String conversationId, @RequestBody InterruptAssistantRequestDto payload) {
        conversationService.interruptLastAssistant(conversationId, payload.spokenText() == null ? "" : payload.spokenText());
        return detail(conversationId);
    }

    @PostMapping("/api/conversations/{conversationId}/select-message")
    public ConversationDetailDto selectMessage(@PathVariable String conversationId, @Valid @RequestBody MessageBranchSelectDto payload) {
        conversationService.selectUserMessage(conversationId, payload.messageId());
        return detail(conversationId);
    }

    @PostMapping("/api/conversations/{conversationId}/compact")
    public ConversationDetailDto compactConversation(@PathVariable String conversationId) {
        summaryService.compactConversation(conversationId);
        return detail(conversationId);
    }

    @PostMapping("/api/conversations/{conversationId}/duplicate")
    public ConversationDetailDto duplicateConversation(@PathVariable String conversationId) {
        ConversationEntity duplicated = conversationService.duplicateConversation(conversationId);
        return detail(duplicated.getId());
    }

    private ConversationDetailDto detail(String conversationId) {
        ConversationView view = conversationService.getConversationViewOrThrow(conversationId);
        return conversationMapper.toDetail(view, conversationService.branchInfo(conversationId));
    }

    private CanvasStateDto canvasState(ConversationEntity conversation) {
        DocumentEntity linkedDocument = documentService.findDocument(conversation.getProject().getId(), conversation.getLinkedDocumentId());
        return new CanvasStateDto(
                conversation.getCanvasMarkdown(),
                timeMapper.format(conversation.getCanvasUpdatedAt()),
                conversation.getCanvasUpdatedBy(),
                linkedDocument == null ? null : documentMapper.toLinked(linkedDocument)
        );
    }

    private CanvasVersionDto canvasVersion(CanvasVersionEntity version) {
        return new CanvasVersionDto(
                version.getVersion(),
                version.getUpdatedBy(),
                timeMapper.format(version.getCreatedAt()),
                version.getCanvasMarkdown(),
                version.getLabel()
        );
    }
}

package net.stoerr.minichatgpt.controller;

import jakarta.validation.Valid;
import java.util.List;
import net.stoerr.minichatgpt.dto.CanvasStateDto;
import net.stoerr.minichatgpt.dto.CanvasUpdateRequestDto;
import net.stoerr.minichatgpt.dto.ConversationDetailDto;
import net.stoerr.minichatgpt.dto.ConversationSummaryDto;
import net.stoerr.minichatgpt.dto.InterruptAssistantRequestDto;
import net.stoerr.minichatgpt.dto.MessageBranchSelectDto;
import net.stoerr.minichatgpt.dto.MoveConversationRequestDto;
import net.stoerr.minichatgpt.dto.RenameConversationRequestDto;
import net.stoerr.minichatgpt.dto.SearchAgentStatusDto;
import net.stoerr.minichatgpt.dto.SearchAgentToggleDto;
import net.stoerr.minichatgpt.mapper.ApiTimeMapper;
import net.stoerr.minichatgpt.mapper.ConversationMapper;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.service.ConversationService;
import net.stoerr.minichatgpt.service.ConversationSummaryService;
import net.stoerr.minichatgpt.service.ConversationView;
import net.stoerr.minichatgpt.service.SearchAgentService;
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

@RestController
@Validated
public class ConversationController {

    private final ConversationService conversationService;
    private final ConversationMapper conversationMapper;
    private final ConversationSummaryService summaryService;
    private final SearchAgentService searchAgentService;
    private final ApiTimeMapper timeMapper;

    public ConversationController(
            ConversationService conversationService,
            ConversationMapper conversationMapper,
            ConversationSummaryService summaryService,
            SearchAgentService searchAgentService,
            ApiTimeMapper timeMapper
    ) {
        this.conversationService = conversationService;
        this.conversationMapper = conversationMapper;
        this.summaryService = summaryService;
        this.searchAgentService = searchAgentService;
        this.timeMapper = timeMapper;
    }

    @GetMapping("/api/conversations")
    public List<ConversationSummaryDto> listConversations(@RequestParam(required = false) String projectId) {
        return conversationService.listConversations(projectId).stream().map(conversationMapper::toSummary).toList();
    }

    @GetMapping("/api/conversations/{conversationId}")
    public ConversationDetailDto conversationDetail(@PathVariable String conversationId) {
        return detail(conversationId);
    }

    @PutMapping("/api/conversations/{conversationId}/canvas")
    public CanvasStateDto updateCanvas(@PathVariable String conversationId, @Valid @RequestBody CanvasUpdateRequestDto payload) {
        ConversationEntity conversation = conversationService.updateCanvas(conversationId, payload.canvasMarkdown() == null ? "" : payload.canvasMarkdown(), "user");
        return new CanvasStateDto(
                conversation.getCanvasMarkdown(),
                timeMapper.format(conversation.getCanvasUpdatedAt()),
                conversation.getCanvasUpdatedBy()
        );
    }

    @PostMapping("/api/conversations/{conversationId}/rename")
    public ResponseEntity<Void> renameConversation(@PathVariable String conversationId, @Valid @RequestBody RenameConversationRequestDto payload) {
        conversationService.renameConversation(conversationId, payload.title());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/conversations/{conversationId}/search-agent")
    public SearchAgentStatusDto toggleSearchAgent(@PathVariable String conversationId, @RequestBody SearchAgentToggleDto payload) {
        if (payload.enabled() && !searchAgentService.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search agent is not configured");
        }
        ConversationEntity conversation = conversationService.setSearchAgentEnabled(conversationId, payload.enabled());
        return new SearchAgentStatusDto(conversation.isSearchAgentEnabled());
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
        ConversationView view = conversationService.getConversationViewOrThrow(conversationId);
        String summary = summaryService.compactSummary(view.activeMessages());
        conversationService.replaceWithCompactMessage(conversationId, summary);
        return detail(conversationId);
    }

    private ConversationDetailDto detail(String conversationId) {
        ConversationView view = conversationService.getConversationViewOrThrow(conversationId);
        return conversationMapper.toDetail(view, conversationService.branchInfo(conversationId));
    }
}

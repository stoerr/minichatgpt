package net.stoerr.minichatgpt.mapper;

import java.util.List;
import java.util.Set;
import java.util.Map;
import net.stoerr.minichatgpt.dto.ConversationDetailDto;
import net.stoerr.minichatgpt.dto.LinkedDocumentDto;
import net.stoerr.minichatgpt.dto.ConversationSummaryDto;
import net.stoerr.minichatgpt.dto.MessageDto;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;
import net.stoerr.minichatgpt.repository.DocumentRepository;
import net.stoerr.minichatgpt.service.ConversationService;
import net.stoerr.minichatgpt.service.ConversationView;
import org.springframework.stereotype.Component;

/**
 * Maps conversation entities and views to API DTOs.
 */
@Component
public class ConversationMapper {

    private final ApiTimeMapper timeMapper;
    private final DocumentRepository documentRepository;

    public ConversationMapper(ApiTimeMapper timeMapper, DocumentRepository documentRepository) {
        this.timeMapper = timeMapper;
        this.documentRepository = documentRepository;
    }

    public ConversationSummaryDto toSummary(ConversationEntity entity) {
        return new ConversationSummaryDto(
                entity.getId(),
                entity.getTitle(),
                entity.getProject().getId(),
                timeMapper.format(entity.getCreatedAt()),
                timeMapper.format(entity.getUpdatedAt()),
                entity.isFavorite(),
                entity.isSearchAgentEnabled(),
                entity.getMemoryScope(),
                entity.isAutomaticMemoryRead(),
                entity.isMemoryWriteEnabled(),
                entity.getProvider()
        );
    }

    public ConversationDetailDto toDetail(ConversationView view) {
        return toDetail(view, Map.of());
    }

    public ConversationDetailDto toDetail(ConversationView view, Map<Long, ConversationService.BranchInfo> branchInfo) {
        ConversationEntity entity = view.conversation();
        List<MessageEntity> visibleMessages = visibleMessages(view.activeMessages());
        return new ConversationDetailDto(
                entity.getId(),
                entity.getTitle(),
                entity.getProject().getId(),
                timeMapper.format(entity.getCreatedAt()),
                timeMapper.format(entity.getUpdatedAt()),
                entity.isFavorite(),
                entity.isSearchAgentEnabled(),
                entity.getMemoryScope(),
                entity.isAutomaticMemoryRead(),
                entity.isMemoryWriteEnabled(),
                entity.getProvider(),
                visibleMessages.stream()
                        .map(message -> {
                            ConversationService.BranchInfo info = branchInfo.get(message.getId());
                            return info == null
                                    ? toMessage(message)
                                    : toMessage(message, info.branchIndex(), info.branchCount(), info.branchPrevId(), info.branchNextId());
                        })
                        .toList(),
                entity.getCanvasMarkdown(),
                timeMapper.format(entity.getCanvasUpdatedAt()),
                entity.getCanvasUpdatedBy(),
                linkedDocument(entity)
        );
    }

    private LinkedDocumentDto linkedDocument(ConversationEntity entity) {
        if (entity.getLinkedDocumentId() == null || entity.getLinkedDocumentId().isBlank()) {
            return null;
        }
        return documentRepository.findByIdAndProject_Id(entity.getLinkedDocumentId(), entity.getProject().getId())
                .map(document -> new LinkedDocumentDto(
                        document.getId(),
                        document.getName(),
                        timeMapper.format(document.getUpdatedAt())
                ))
                .orElse(null);
    }

    private List<MessageEntity> visibleMessages(List<MessageEntity> messages) {
        Set<Long> hiddenIds = messages.stream()
                .filter(this::isHiddenBootstrapDatetimeAssistant)
                .map(MessageEntity::getId)
                .collect(java.util.stream.Collectors.toSet());
        return messages.stream()
                .filter(message -> !hiddenIds.contains(message.getId()))
                .filter(message -> !isHiddenBootstrapDatetimeTool(message, hiddenIds))
                .toList();
    }

    private boolean isHiddenBootstrapDatetimeAssistant(MessageEntity message) {
        return "assistant".equals(message.getRole())
                && (message.getContent() == null || message.getContent().isBlank())
                && message.getToolCalls() != null
                && message.getToolCalls().size() == 1
                && "current_datetime".equals(message.getToolCalls().get(0).function().name());
    }

    private boolean isHiddenBootstrapDatetimeTool(MessageEntity message, Set<Long> hiddenAssistantIds) {
        return "tool".equals(message.getRole())
                && "current_datetime".equals(message.getToolName())
                && message.getParentId() != null
                && hiddenAssistantIds.contains(message.getParentId());
    }

    public MessageDto toMessage(MessageEntity entity) {
        return toMessage(entity, null, null, null, null);
    }

    public MessageDto toMessage(
            MessageEntity entity,
            Integer branchIndex,
            Integer branchCount,
            Long branchPrevId,
            Long branchNextId
    ) {
        List<net.stoerr.minichatgpt.service.ToolCallSpec> toolCalls = entity.getToolCalls() == null || entity.getToolCalls().isEmpty() ? null : entity.getToolCalls();
        String toolCallId = entity.getToolCallId();
        String toolName = entity.getToolName();
        return new MessageDto(
                entity.getId(),
                entity.getRole(),
                entity.getContent(),
                timeMapper.format(entity.getCreatedAt()),
                entity.getMetadata(),
                toolCalls,
                toolCallId,
                toolName,
                branchIndex,
                branchCount,
                branchPrevId,
                branchNextId
        );
    }
}

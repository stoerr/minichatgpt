package net.stoerr.minichatgpt.dto;

import java.util.List;
import net.stoerr.minichatgpt.model.MemoryScope;

/**
 * DTO for full conversation details.
 */
public record ConversationDetailDto(
        String id,
        String title,
        String projectId,
        String createdAt,
        String updatedAt,
        boolean favorite,
        boolean searchAgentEnabled,
        MemoryScope memoryScope,
        boolean automaticMemoryRead,
        boolean memoryWriteEnabled,
        String provider,
        List<MessageDto> messages,
        String canvasMarkdown,
        String canvasUpdatedAt,
        String canvasUpdatedBy,
        LinkedDocumentDto linkedDocument
) { }

package net.stoerr.minichatgpt.dto;

import java.util.List;

/**
 * DTO for full conversation details.
 */
public record ConversationDetailDto(
        String id,
        String title,
        String projectId,
        String createdAt,
        String updatedAt,
        boolean searchAgentEnabled,
        List<MessageDto> messages,
        String canvasMarkdown,
        String canvasUpdatedAt,
        String canvasUpdatedBy,
        LinkedDocumentDto linkedDocument
) { }

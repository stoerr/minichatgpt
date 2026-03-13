package net.stoerr.minichatgpt.dto;

import java.util.List;

/**
 * DTO for chat responses.
 */
public record ChatResponseDto(
        String conversationId,
        String title,
        String updatedAt,
        String projectId,
        String reply,
        List<MessageDto> messages,
        boolean searchAgentEnabled,
        String canvasMarkdown,
        String canvasUpdatedBy
) { }

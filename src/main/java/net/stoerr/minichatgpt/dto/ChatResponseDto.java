package net.stoerr.minichatgpt.dto;

import java.util.List;
import net.stoerr.minichatgpt.model.MemoryScope;

/**
 * DTO for chat responses.
 */
public record ChatResponseDto(
        String conversationId,
        String title,
        String updatedAt,
        String projectId,
        boolean favorite,
        String reply,
        List<MessageDto> messages,
        boolean searchAgentEnabled,
        MemoryScope memoryScope,
        boolean automaticMemoryRead,
        boolean memoryWriteEnabled,
        String provider,
        String canvasMarkdown,
        String canvasUpdatedBy,
        String canvasUpdatedAt,
        TokenUsage usage
) { }

package net.stoerr.minichatgpt.dto;

import net.stoerr.minichatgpt.model.MemoryScope;

/**
 * DTO for conversation list entries.
 */
public record ConversationSummaryDto(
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
        String provider
) { }

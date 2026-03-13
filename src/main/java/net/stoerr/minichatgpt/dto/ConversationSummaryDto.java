package net.stoerr.minichatgpt.dto;

/**
 * DTO for conversation list entries.
 */
public record ConversationSummaryDto(
        String id,
        String title,
        String projectId,
        String createdAt,
        String updatedAt,
        boolean searchAgentEnabled
) { }

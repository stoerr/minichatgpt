package net.stoerr.minichatgpt.dto;

public record ConversationSummaryDto(
        String id,
        String title,
        String projectId,
        String createdAt,
        String updatedAt,
        boolean searchAgentEnabled
) { }

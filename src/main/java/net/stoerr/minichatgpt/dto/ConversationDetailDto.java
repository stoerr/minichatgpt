package net.stoerr.minichatgpt.dto;

import java.util.List;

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
        String canvasUpdatedBy
) { }

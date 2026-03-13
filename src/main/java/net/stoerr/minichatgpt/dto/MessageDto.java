package net.stoerr.minichatgpt.dto;

import java.util.List;
import net.stoerr.minichatgpt.service.MessageMetadata;
import net.stoerr.minichatgpt.service.ToolCallSpec;

/**
 * DTO for conversation messages.
 */
public record MessageDto(
        long id,
        String role,
        String content,
        String createdAt,
        MessageMetadata metadata,
        List<ToolCallSpec> toolCalls,
        String toolCallId,
        String name,
        Integer branchIndex,
        Integer branchCount,
        Long branchPrevId,
        Long branchNextId
) { }

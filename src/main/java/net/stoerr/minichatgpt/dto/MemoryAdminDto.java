package net.stoerr.minichatgpt.dto;

/**
 * DTO for memory management views.
 */
public record MemoryAdminDto(
        String id,
        String scope,
        String projectId,
        String projectName,
        String summary,
        String content,
        String updatedAt
) { }

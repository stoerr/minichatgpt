package net.stoerr.minichatgpt.dto;

/**
 * DTO for full document details.
 */
public record DocumentDetailDto(
        String id,
        String projectId,
        String name,
        String originalFilename,
        String mimeType,
        long size,
        String summary,
        String createdAt,
        String updatedAt,
        String content
) { }

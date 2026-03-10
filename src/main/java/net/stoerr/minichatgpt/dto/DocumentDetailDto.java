package net.stoerr.minichatgpt.dto;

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

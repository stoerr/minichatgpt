package net.stoerr.minichatgpt.dto;

public record DocumentSummaryDto(
        String id,
        String projectId,
        String name,
        String originalFilename,
        String mimeType,
        long size,
        String summary,
        String createdAt,
        String updatedAt
) { }

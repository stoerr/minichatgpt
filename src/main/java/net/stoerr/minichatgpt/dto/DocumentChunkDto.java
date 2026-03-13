package net.stoerr.minichatgpt.dto;

/**
 * DTO for document chunk details.
 */
public record DocumentChunkDto(
        String id,
        String documentId,
        String projectId,
        int chunkIndex,
        String heading,
        String summary,
        String content,
        String updatedAt
) { }

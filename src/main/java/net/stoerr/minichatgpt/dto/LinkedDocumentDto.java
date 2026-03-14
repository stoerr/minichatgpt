package net.stoerr.minichatgpt.dto;

/**
 * DTO for a conversation-linked document reference.
 */
public record LinkedDocumentDto(
        String id,
        String name,
        String updatedAt
) { }

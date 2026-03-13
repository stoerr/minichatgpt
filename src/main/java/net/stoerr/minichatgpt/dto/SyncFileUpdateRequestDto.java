package net.stoerr.minichatgpt.dto;

/**
 * DTO for updating a synced knowledge base file.
 */
public record SyncFileUpdateRequestDto(
        String md5,
        String contentBase64,
        String path
) { }

package net.stoerr.minichatgpt.dto;

/**
 * DTO for synced file metadata.
 */
public record SyncFileMetaDto(
        String id,
        String path,
        String md5,
        long size,
        String updatedAt
) { }

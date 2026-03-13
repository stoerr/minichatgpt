package net.stoerr.minichatgpt.dto;

/**
 * DTO for full synced file details.
 */
public record SyncFileDetailDto(
        String id,
        String path,
        String md5,
        long size,
        String updatedAt,
        String contentBase64
) { }
